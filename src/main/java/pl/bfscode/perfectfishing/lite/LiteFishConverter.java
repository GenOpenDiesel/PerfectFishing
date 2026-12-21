package pl.bfscode.perfectfishing.lite;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.block.ShulkerBox;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import pl.bfscode.perfectfishing.util.Tasks;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Zamienia ryby LiteFish (PDC litefish:id + litefish:weight) na ryby EvenMoreFish.
 * Leniwie: wejscie gracza (ekwipunek + enderchest), otwarcie kontenera (takze GUI
 * VariableEnderChests), podniesienie przedmiotu. Do tego komenda /pfish konwertuj.
 */
public final class LiteFishConverter implements Listener {

    public static final class Target {
        public final String rarity;
        public final String fish;
        public final String name;
        public final String color;
        public final double exp;
        public final double price;

        Target(String rarity, String fish, String name, String color, double exp, double price) {
            this.rarity = rarity;
            this.fish = fish;
            this.name = name;
            this.color = color;
            this.exp = exp;
            this.price = price;
        }

        public String key() {
            return rarity + "/" + fish;
        }
    }

    private static final NamespacedKey LF_ID = new NamespacedKey("litefish", "id");
    private static final NamespacedKey LF_WEIGHT = new NamespacedKey("litefish", "weight");

    private final JavaPlugin plugin;
    private final EmfBridge emf;
    private final Map<String, Target> map = new HashMap<>();
    private final Set<String> warnedUnknown = ConcurrentHashMap.newKeySet();
    private final AtomicLong total = new AtomicLong();
    private boolean enabled;
    private boolean onJoin;
    private boolean onOpen;
    private boolean onPickup;
    private boolean logToFile;
    private volatile boolean warnedNoEmf;

    public LiteFishConverter(JavaPlugin plugin, EmfBridge emf) {
        this.plugin = plugin;
        this.emf = emf;
    }

    public void load(ConfigurationSection cfg) {
        enabled = cfg == null || cfg.getBoolean("enabled", true);
        onJoin = cfg == null || cfg.getBoolean("przy-wejsciu", true);
        onOpen = cfg == null || cfg.getBoolean("przy-otwarciu-kontenera", true);
        onPickup = cfg == null || cfg.getBoolean("przy-podniesieniu", true);
        logToFile = cfg == null || cfg.getBoolean("log-do-pliku", true);
        map.clear();
        YamlConfiguration y = new YamlConfiguration();
        File override = new File(plugin.getDataFolder(), "litefish-mapa.yml");
        try {
            if (override.exists()) {
                y = YamlConfiguration.loadConfiguration(override);
            } else {
                try (InputStreamReader r = new InputStreamReader(plugin.getResource("litefish-mapa.yml"), StandardCharsets.UTF_8)) {
                    y = YamlConfiguration.loadConfiguration(r);
                }
            }
        } catch (IOException | NullPointerException e) {
            plugin.getLogger().warning("Brak litefish-mapa.yml: " + e);
        }
        ConfigurationSection f = y.getConfigurationSection("fish");
        if (f != null) {
            for (String id : f.getKeys(false)) {
                ConfigurationSection s = f.getConfigurationSection(id);
                map.put(id, new Target(s.getString("rarity"), s.getString("fish"), s.getString("name", id),
                        s.getString("color", "#FFFFFF"), s.getDouble("exp"), s.getDouble("price")));
            }
        }
    }

    public Map<String, Target> mapping() {
        return map;
    }

    public long totalConverted() {
        return total.get();
    }

    public static boolean isLiteFish(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return false;
        }
        return item.getItemMeta().getPersistentDataContainer().has(LF_ID);
    }

    private static String readId(PersistentDataContainer pdc) {
        if (pdc.has(LF_ID, PersistentDataType.STRING)) {
            return pdc.get(LF_ID, PersistentDataType.STRING);
        }
        if (pdc.has(LF_ID, PersistentDataType.LONG)) {
            return String.valueOf(pdc.get(LF_ID, PersistentDataType.LONG));
        }
        if (pdc.has(LF_ID, PersistentDataType.INTEGER)) {
            return String.valueOf(pdc.get(LF_ID, PersistentDataType.INTEGER));
        }
        return null;
    }

    private static UUID anglerFromLore(ItemMeta meta) {
        List<Component> lore = meta.lore();
        if (lore == null) {
            return null;
        }
        for (Component line : lore) {
            String plain = PlainTextComponentSerializer.plainText().serialize(line).trim();
            if (plain.startsWith("Angler:") || plain.startsWith("Wędkarz:")) {
                String name = plain.substring(plain.indexOf(':') + 1).trim();
                if (!name.isEmpty()) {
                    OfflinePlayer p = Bukkit.getOfflinePlayerIfCached(name);
                    return p == null ? null : p.getUniqueId();
                }
            }
        }
        return null;
    }

    /** Zwraca nowy przedmiot albo null, jesli nic nie zmieniono. Zawartosc shulkerow tez. */
    public ItemStack convert(ItemStack item, int[] counter) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return null;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta instanceof BlockStateMeta bsm && bsm.hasBlockState() && bsm.getBlockState() instanceof ShulkerBox box) {
            boolean changed = false;
            Inventory inv = box.getInventory();
            for (int i = 0; i < inv.getSize(); i++) {
                ItemStack converted = convert(inv.getItem(i), counter);
                if (converted != null) {
                    inv.setItem(i, converted);
                    changed = true;
                }
            }
            if (changed) {
                bsm.setBlockState(box);
                ItemStack copy = item.clone();
                copy.setItemMeta(bsm);
                return copy;
            }
            return null;
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        if (!pdc.has(LF_ID)) {
            return null;
        }
        String id = readId(pdc);
        Target t = id == null ? null : map.get(id);
        if (t == null) {
            if (warnedUnknown.add(String.valueOf(id))) {
                plugin.getLogger().warning("Konwersja: nieznane id ryby LiteFish " + id + " (" + item.getType() + ") - zostawiam bez zmian.");
            }
            return null;
        }
        Double weight = pdc.get(LF_WEIGHT, PersistentDataType.DOUBLE);
        float length = weight == null || weight <= 0 ? 1.0F : (float) (Math.round(weight * 100.0D) / 100.0D);
        ItemStack fish = emf.createFish(t.rarity, t.fish, length, anglerFromLore(meta));
        if (fish == null) {
            if (!warnedNoEmf) {
                warnedNoEmf = true;
                plugin.getLogger().warning("Konwersja: EvenMoreFish nie ma ryby " + t.key() + " (brak EMF albo emf-config nie wgrany).");
            }
            return null;
        }
        fish.setAmount(item.getAmount());
        counter[0] += item.getAmount();
        return fish;
    }

    /** Konwertuje inwentarz w miejscu, zwraca liczbe skonwertowanych sztuk. */
    public int convertInventory(Inventory inv) {
        if (!enabled || inv == null) {
            return 0;
        }
        int[] counter = {0};
        ItemStack[] contents = inv.getContents();
        boolean any = false;
        for (int i = 0; i < contents.length; i++) {
            ItemStack converted = convert(contents[i], counter);
            if (converted != null) {
                contents[i] = converted;
                any = true;
            }
        }
        if (any) {
            inv.setContents(contents);
        }
        return counter[0];
    }

    /** Ekwipunek + enderchest vanilla; wolac na watku gracza. */
    public int convertPlayer(Player player, String where) {
        if (!enabled || !emf.isAvailable()) {
            return 0;
        }
        int n = convertInventory(player.getInventory()) + convertInventory(player.getEnderChest());
        if (n > 0) {
            report(player.getName(), where, n);
        }
        return n;
    }

    public void report(String who, String where, int n) {
        total.addAndGet(n);
        plugin.getLogger().info("Konwersja LiteFish -> EMF: " + who + " (" + where + "): " + n + " szt.");
        if (!logToFile) {
            return;
        }
        String line = "[" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) + "] "
                + who + " " + where + " " + n + System.lineSeparator();
        Tasks.async(plugin, () -> {
            try {
                Files.writeString(new File(plugin.getDataFolder(), "konwersja.log").toPath(), line, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException e) {
                plugin.getLogger().warning("Nie mozna zapisac konwersja.log: " + e.getMessage());
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        if (!enabled || !onJoin) {
            return;
        }
        Player player = event.getPlayer();
        Tasks.entityLater(plugin, player, () -> convertPlayer(player, "wejscie"), 20L);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        if (!enabled || !onOpen || !emf.isAvailable()) {
            return;
        }
        Inventory top = event.getInventory();
        int n = convertInventory(top);
        if (event.getPlayer() instanceof Player p) {
            n += convertInventory(p.getInventory());
        }
        if (n > 0) {
            report(event.getPlayer().getName(), "kontener " + top.getType(), n);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (!enabled || !onPickup || !(event.getEntity() instanceof Player p)) {
            return;
        }
        ItemStack stack = event.getItem().getItemStack();
        if (!isLiteFish(stack) && !(stack.getItemMeta() instanceof BlockStateMeta)) {
            return;
        }
        if (!emf.isAvailable()) {
            return;
        }
        int[] counter = {0};
        ItemStack converted = convert(stack, counter);
        if (converted != null) {
            event.getItem().setItemStack(converted);
            report(p.getName(), "podniesienie", counter[0]);
        }
    }
}
