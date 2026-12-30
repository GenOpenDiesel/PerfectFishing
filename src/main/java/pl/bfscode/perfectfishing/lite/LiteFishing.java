package pl.bfscode.perfectfishing.lite;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.Statistic;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.util.Vector;
import pl.bfscode.perfectfishing.PerfectFishingPlugin;
import pl.bfscode.perfectfishing.util.Tasks;

import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Lowienie "jak LiteFish" na EvenMoreFish:
 * - woda: przy braniu (BITE) od razu odpalamy minigre jak LiteFish (start-on-bite: false = dopiero po zacieciu); po wygranej
 *   wypuszczamy syntetyczny CAUGHT_FISH, ktory EMF zamienia na swoja rybe,
 * - lawa: wlasny spławik (LavaHook) + lup z config.yml (EMF na Folii nie ma lawy),
 * - poziomy wedkarza i statystyki (AnglerData), podsumowanie polowu nad spławikiem.
 */
public final class LiteFishing implements Listener {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('§').hexColors().useUnusualXRepeatedCharacterHexFormat().build();

    private final PerfectFishingPlugin plugin;
    private final EmfBridge emf;
    private final AnglerData data;
    private final LiteFishConverter converter;
    private final Map<UUID, LiteGame> games = new ConcurrentHashMap<>();
    private final Map<UUID, LavaHook> lavaHooks = new ConcurrentHashMap<>();
    private final ThreadLocal<Boolean> synthetic = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private final Map<String, Double> expByKey = new HashMap<>();
    private final Map<String, Double> priceByKey = new HashMap<>();
    private final AnglerData.Levels levels = new AnglerData.Levels();

    private boolean enabled;
    private double chancePercent;
    private boolean startOnBite;
    private int maxGameTicks;
    private GameStyle waterStyle;
    private GameStyle lavaStyle;
    private String successTitle;
    private String successSubtitle;
    private String failTitle;
    private String failSubtitle;
    private String successSound;
    private String failSound;
    private boolean lavaEnabled;
    private List<String> lavaWorlds;
    private Range lavaWait;
    private int lavaBiteTicks;
    private LavaLoot lavaLoot;
    private String lavaCatchMessage;
    private boolean levelsEnabled;
    private String levelUpMessage;
    private double defaultExp;
    private boolean summaryEnabled;
    private int summaryTicks;
    private List<String> summaryLines;

    public LiteFishing(PerfectFishingPlugin plugin, EmfBridge emf, AnglerData data, LiteFishConverter converter) {
        this.plugin = plugin;
        this.emf = emf;
        this.data = data;
        this.converter = converter;
    }

    public AnglerData data() {
        return data;
    }

    public AnglerData.Levels levels() {
        return levels;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void load(FileConfiguration cfg) {
        enabled = "litefish".equalsIgnoreCase(cfg.getString("minigame-mode", "litefish"));
        ConfigurationSection lf = cfg.getConfigurationSection("litefish");
        chancePercent = lf == null ? 100.0D : lf.getDouble("chance-percent", 100.0D);
        startOnBite = lf == null || lf.getBoolean("start-on-bite", true);
        maxGameTicks = (lf == null ? 30 : Math.max(5, lf.getInt("max-seconds", 30))) * 20;
        waterStyle = GameStyle.load(lf == null ? null : lf.getConfigurationSection("water"), GameStyle.WATER_DEFAULT);
        lavaStyle = GameStyle.load(lf == null ? null : lf.getConfigurationSection("lava"), GameStyle.LAVA_DEFAULT);
        successTitle = str(lf, "messages.success-title", "");
        successSubtitle = str(lf, "messages.success-subtitle", "");
        failTitle = str(lf, "messages.fail-title", "<red>Ryba uciekła!");
        failSubtitle = str(lf, "messages.fail-subtitle", "");
        successSound = str(lf, "sounds.success", "ENTITY_FISHING_BOBBER_RETRIEVE");
        failSound = str(lf, "sounds.fail", "ITEM_SHIELD_BREAK");

        ConfigurationSection lava = cfg.getConfigurationSection("lava-fishing");
        lavaEnabled = lava != null && lava.getBoolean("enabled", true);
        lavaWorlds = lava == null ? List.of() : lava.getStringList("worlds");
        lavaWait = Range.parse(lava == null ? "1-5" : lava.getString("wait-seconds", "1-5"), 3);
        lavaBiteTicks = lava == null ? 60 : lava.getInt("bite-ticks", 60);
        lavaLoot = LavaLoot.load(lava == null ? null : lava.getMapList("loot"), plugin.getLogger());
        lavaCatchMessage = lava == null ? "" : lava.getString("catch-message", "");

        ConfigurationSection lv = cfg.getConfigurationSection("levels");
        levelsEnabled = lv == null || lv.getBoolean("enabled", true);
        levelUpMessage = lv == null ? "" : lv.getString("level-up-message", "");
        defaultExp = lv == null ? 0 : lv.getDouble("default-exp", 0);
        levels.names.clear();
        levels.need.clear();
        levels.rewards.clear();
        if (lv != null) {
            int i = 0;
            for (Map<?, ?> m : lv.getMapList("list")) {
                levels.names.add(String.valueOf(m.get("name")));
                Object need = m.get("need-exp");
                levels.need.add(need instanceof Number n ? n.doubleValue() : 0.0D);
                Object rewards = m.get("rewards");
                if (rewards instanceof List<?> l) {
                    List<String> cmds = new ArrayList<>();
                    l.forEach(o -> cmds.add(String.valueOf(o)));
                    levels.rewards.put(i, cmds);
                }
                i++;
            }
        }

        ConfigurationSection sm = cfg.getConfigurationSection("catch-summary");
        summaryEnabled = sm != null && sm.getBoolean("enabled", true);
        summaryTicks = sm == null ? 80 : sm.getInt("ticks", 80);
        summaryLines = sm == null ? List.of() : sm.getStringList("lines");

        expByKey.clear();
        priceByKey.clear();
        converter.mapping().values().forEach(t -> {
            expByKey.put(t.key(), t.exp);
            priceByKey.put(t.key(), t.price);
            data.putFishName(t.key(), LiteFishImporter.legacyName(t));
        });
        for (Map<?, ?> m : lava == null ? List.<Map<?, ?>>of() : lava.getMapList("loot")) {
            Object items = m.get("items");
            if (items instanceof List<?> l) {
                for (Object o : l) {
                    if (o instanceof Map<?, ?> it && it.get("id") != null && it.get("exp") instanceof Number n) {
                        expByKey.put("litefish/" + it.get("id"), n.doubleValue());
                    }
                }
            }
        }
    }

    private static String str(ConfigurationSection s, String path, String def) {
        return s == null ? def : s.getString(path, def);
    }

    public void shutdown() {
        games.values().forEach(g -> Tasks.cancel(g.task));
        games.clear();
        new ArrayList<>(lavaHooks.values()).forEach(LavaHook::stop);
    }

    // ------------------------------------------------------------------ zdarzenia

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFishLowest(PlayerFishEvent event) {
        if (!enabled || synthetic.get()) {
            return;
        }
        Player player = event.getPlayer();
        PlayerFishEvent.State state = event.getState();
        LiteGame game = games.get(player.getUniqueId());

        if (game != null) {
            if (state == PlayerFishEvent.State.FISHING) {
                return;
            }
            if (!isPlayerReel(state)) {
                // BITE / LURED / FAILED_ATTEMPT wysyla sam spławik (np. koniec brania), to nie klik gracza.
                event.setCancelled(true);
                return;
            }
            if (!event.getHook().equals(game.hook)) {
                endGame(game);
                return;
            }
            if (!game.lava && state == PlayerFishEvent.State.CAUGHT_FISH && event.getCaught() instanceof Item item) {
                game.vanillaItem = item.getItemStack().clone();
                game.vanillaExp = event.getExpToDrop();
            }
            cancel(event);
            handleClick(player, game);
            return;
        }

        if (state == PlayerFishEvent.State.CAUGHT_FISH && !event.isCancelled()) {
            if (plugin.isEmfFishingDisabled(player)) {
                return;
            }
            // Przy start-on-bite szansa byla juz losowana przy braniu.
            if (startOnBite ? chancePercent < 100.0D
                    : ThreadLocalRandom.current().nextDouble() * 100.0D >= chancePercent) {
                return;
            }
            ItemStack vanilla = event.getCaught() instanceof Item item ? item.getItemStack().clone() : null;
            LiteGame g = new LiteGame(player.getUniqueId(), event.getHook(), handOf(event), false, waterStyle,
                    Range.parse(waterStyle.targetScore, 3).randomInt());
            g.vanillaItem = vanilla;
            g.vanillaExp = event.getExpToDrop();
            cancel(event);
            startGame(player, g);
            return;
        }

        if (state == PlayerFishEvent.State.REEL_IN || state == PlayerFishEvent.State.IN_GROUND
                || state == PlayerFishEvent.State.FAILED_ATTEMPT) {
            LavaHook lh = lavaHooks.get(event.getHook().getUniqueId());
            if (lh == null || !lh.isInLava()) {
                return;
            }
            if (!lh.isBiting()) {
                lh.stop();
                return;
            }
            LavaLoot.Entry entry = lavaLoot.roll();
            if (entry == null) {
                lh.stop();
                return;
            }
            cancel(event);
            startLavaGame(player, lh, handOf(event), entry);
        }
    }

    /** Woda: minigra rusza sama przy braniu (jak w LiteFish), bez wczesniejszego zaciecia. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBite(PlayerFishEvent event) {
        if (!enabled || !startOnBite || synthetic.get() || event.getState() != PlayerFishEvent.State.BITE) {
            return;
        }
        Player player = event.getPlayer();
        if (games.containsKey(player.getUniqueId()) || plugin.isEmfFishingDisabled(player)
                || ThreadLocalRandom.current().nextDouble() * 100.0D >= chancePercent) {
            return;
        }
        LiteGame g = new LiteGame(player.getUniqueId(), event.getHook(), handOf(event), false, waterStyle,
                Range.parse(waterStyle.targetScore, 3).randomInt());
        g.vanillaExp = ThreadLocalRandom.current().nextInt(1, 7);
        startGame(player, g);
    }

    /** Lawa: branie z LavaHook (watek spławika). Minigre odpalamy na watku gracza. */
    private void onLavaBite(LavaHook lh) {
        Player player = Bukkit.getPlayer(lh.playerId);
        if (!startOnBite || player == null) {
            return;
        }
        Tasks.entity(plugin, player, () -> {
            if (!lh.isBiting() || !lh.hook.isValid() || games.containsKey(player.getUniqueId())) {
                return;
            }
            LavaLoot.Entry entry = lavaLoot.roll();
            if (entry != null) {
                startLavaGame(player, lh, rodHand(player), entry);
            }
        });
    }

    private void startLavaGame(Player player, LavaHook lh, EquipmentSlot hand, LavaLoot.Entry entry) {
        lh.enterGame();
        LiteGame g = new LiteGame(player.getUniqueId(), lh.hook, hand, true, lavaStyle, Math.max(1, entry.health));
        List<ItemStack> loot = new ArrayList<>();
        loot.add(entry.create());
        g.lavaLoot = loot;
        g.lavaExp = entry.exp;
        g.lavaLootId = entry.id;
        startGame(player, g);
    }

    private static boolean isPlayerReel(PlayerFishEvent.State state) {
        return state == PlayerFishEvent.State.REEL_IN || state == PlayerFishEvent.State.CAUGHT_FISH
                || state == PlayerFishEvent.State.IN_GROUND || state == PlayerFishEvent.State.CAUGHT_ENTITY;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCast(PlayerFishEvent event) {
        if (!enabled || !lavaEnabled || synthetic.get() || event.getState() != PlayerFishEvent.State.FISHING
                || lavaLoot.isEmpty()) {
            return;
        }
        Player player = event.getPlayer();
        if (!lavaWorlds.isEmpty() && !lavaWorlds.contains(player.getWorld().getName())) {
            return;
        }
        if (plugin.isEmfFishingDisabled(player)) {
            return;
        }
        FishHook hook = event.getHook();
        new LavaHook(plugin, lavaHooks, hook, player.getUniqueId(), lavaWait, lavaBiteTicks, this::onLavaBite).start();
    }

    /** Statystyki i poziomy: kazdy udany polow ryby EMF (takze nasz syntetyczny). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCaught(PlayerFishEvent event) {
        if (event.getState() != PlayerFishEvent.State.CAUGHT_FISH || !(event.getCaught() instanceof Item item)) {
            return;
        }
        ItemStack stack = item.getItemStack();
        EmfBridge.FishInfo info = emf.fishInfo(stack);
        if (info == null) {
            return;
        }
        String name = displayName(stack);
        double exp = expByKey.getOrDefault(info.key(), defaultExp);
        recordCatch(event.getPlayer(), info.key(), name, info.length(), exp);
        if (summaryEnabled && synthetic.get()) {
            double price = priceByKey.getOrDefault(info.key(), 0.0D) * Math.max(info.length(), 0);
            LiteGame g = lastGame.remove(event.getPlayer().getUniqueId());
            long ms = g == null ? 0 : System.currentTimeMillis() - g.startMs;
            showSummary(event.getHook().getLocation(), name, info.length(), price, ms);
        }
    }

    private final Map<UUID, LiteGame> lastGame = new ConcurrentHashMap<>();

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        LiteGame g = games.remove(event.getPlayer().getUniqueId());
        if (g != null) {
            Tasks.cancel(g.task);
        }
        lastGame.remove(event.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------ minigra

    private static EquipmentSlot handOf(PlayerFishEvent event) {
        EquipmentSlot hand = event.getHand();
        if (hand != null) {
            return hand;
        }
        return rodHand(event.getPlayer());
    }

    private static EquipmentSlot rodHand(Player player) {
        return player.getInventory().getItemInMainHand().getType() == org.bukkit.Material.FISHING_ROD
                ? EquipmentSlot.HAND : EquipmentSlot.OFF_HAND;
    }

    private static void cancel(PlayerFishEvent event) {
        event.setCancelled(true);
        event.setExpToDrop(0);
        Entity caught = event.getCaught();
        if (caught instanceof Item item && item.isValid()) {
            item.remove();
        }
    }

    private void startGame(Player player, LiteGame game) {
        games.put(player.getUniqueId(), game);
        showGame(player, game);
        game.task = Tasks.entityTimer(plugin, player, t -> {
            if (game.finished) {
                t.cancel();
                return;
            }
            if (!player.isOnline() || !game.hook.isValid() || game.ticks() > maxGameTicks) {
                lose(player, game);
                return;
            }
            if (game.tick()) {
                showGame(player, game);
            }
        }, () -> games.remove(player.getUniqueId(), game), 1L, 1L);
    }

    private void showGame(Player player, LiteGame game) {
        player.showTitle(Title.title(MM.deserialize(game.renderTitle()), MM.deserialize(game.renderSubtitle()),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(1000), Duration.ZERO)));
    }

    private void handleClick(Player player, LiteGame game) {
        long reaction = game.reactionMs();
        LiteGame.Result r = game.click();
        plugin.feedMinigameClick(player, reaction, r == LiteGame.Result.HIT || r == LiteGame.Result.WIN);
        switch (r) {
            case HIT -> {
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_HARP, 0.7F, 1.4F);
                showGame(player, game);
            }
            case MISS -> {
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.7F, 0.6F);
                showGame(player, game);
            }
            case WIN -> win(player, game);
            case LOSE -> lose(player, game);
        }
    }

    private void endGame(LiteGame game) {
        game.finished = true;
        Tasks.cancel(game.task);
        games.remove(game.playerId, game);
    }

    private void lose(Player player, LiteGame game) {
        endGame(game);
        plugin.recordMinigameResult(player.getUniqueId(), false);
        data.recordFail(player.getUniqueId());
        title(player, failTitle, failSubtitle);
        sound(player, failSound, 1.5F);
        removeHook(game);
    }

    private void win(Player player, LiteGame game) {
        endGame(game);
        plugin.recordMinigameResult(player.getUniqueId(), true);
        sound(player, successSound, 1.0F);
        if (!successTitle.isEmpty() || !successSubtitle.isEmpty()) {
            title(player, successTitle, successSubtitle);
        } else {
            player.clearTitle();
        }
        if (game.lava) {
            giveLava(player, game);
        } else {
            giveWater(player, game);
        }
        removeHook(game);
    }

    private void removeHook(LiteGame game) {
        LavaHook lh = lavaHooks.get(game.hook.getUniqueId());
        if (lh != null) {
            lh.stop();
        }
        if (game.hook.isValid()) {
            game.hook.remove();
        }
    }

    private void giveWater(Player player, LiteGame game) {
        FishHook hook = game.hook;
        if (!hook.isValid()) {
            return;
        }
        ItemStack base = game.vanillaItem != null ? game.vanillaItem : new ItemStack(org.bukkit.Material.COD);
        Location hl = hook.getLocation();
        Item item = hook.getWorld().dropItem(hl, base);
        PlayerFishEvent ev = new PlayerFishEvent(player, item, hook, game.hand, PlayerFishEvent.State.CAUGHT_FISH);
        ev.setExpToDrop(game.vanillaExp);
        lastGame.put(player.getUniqueId(), game);
        synthetic.set(Boolean.TRUE);
        try {
            Bukkit.getPluginManager().callEvent(ev);
        } finally {
            synthetic.set(Boolean.FALSE);
            lastGame.remove(player.getUniqueId());
        }
        if (ev.isCancelled()) {
            if (item.isValid()) {
                item.remove();
            }
            return;
        }
        if (item.isValid()) {
            Location pl = player.getLocation();
            double dx = pl.getX() - hl.getX();
            double dy = pl.getY() - hl.getY();
            double dz = pl.getZ() - hl.getZ();
            item.setVelocity(new Vector(dx * 0.1D, dy * 0.1D + Math.sqrt(Math.sqrt(dx * dx + dy * dy + dz * dz)) * 0.08D, dz * 0.1D));
        }
        if (ev.getExpToDrop() > 0) {
            int xp = ev.getExpToDrop();
            player.getWorld().spawn(player.getLocation().add(0.0D, 0.5D, 0.5D), ExperienceOrb.class, o -> o.setExperience(xp));
        }
        player.incrementStatistic(Statistic.FISH_CAUGHT);
        damageRod(player, game.hand);
    }

    private void giveLava(Player player, LiteGame game) {
        String names = "";
        for (ItemStack it : game.lavaLoot) {
            names = it.getAmount() + "x " + it.getType().name().toLowerCase(Locale.ROOT);
            Map<Integer, ItemStack> rest = player.getInventory().addItem(it.clone());
            rest.values().forEach(r -> player.getWorld().dropItemNaturally(player.getLocation(), r));
        }
        player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 1.0F, 1.0F);
        damageRod(player, game.hand);
        player.incrementStatistic(Statistic.FISH_CAUGHT);
        recordCatch(player, "litefish/" + game.lavaLootId, null, 0, game.lavaExp);
        if (lavaCatchMessage != null && !lavaCatchMessage.isEmpty()) {
            ItemStack first = game.lavaLoot.get(0);
            player.sendMessage(MM.deserialize(lavaCatchMessage
                    .replace("%amount%", String.valueOf(first.getAmount()))
                    .replace("%item%", "<lang:" + first.getType().translationKey() + ">")));
        }
        if (summaryEnabled) {
            ItemStack first = game.lavaLoot.get(0);
            showSummary(game.hook.getLocation(), "<lang:" + first.getType().translationKey() + "> x" + first.getAmount(), 0, 0,
                    System.currentTimeMillis() - game.startMs);
        }
    }

    private void damageRod(Player player, EquipmentSlot hand) {
        ItemStack rod = player.getInventory().getItem(hand);
        if (rod == null || rod.getType() != org.bukkit.Material.FISHING_ROD || player.getGameMode() == org.bukkit.GameMode.CREATIVE) {
            return;
        }
        ItemMeta meta = rod.getItemMeta();
        if (!(meta instanceof Damageable dmg) || meta.isUnbreakable()) {
            return;
        }
        Enchantment unb = org.bukkit.Registry.ENCHANTMENT.get(org.bukkit.NamespacedKey.minecraft("unbreaking"));
        int unbreaking = unb == null ? 0 : rod.getEnchantmentLevel(unb);
        if (unbreaking > 0 && ThreadLocalRandom.current().nextInt(unbreaking + 1) > 0) {
            return;
        }
        dmg.setDamage(dmg.getDamage() + 1);
        if (dmg.getDamage() >= rod.getType().getMaxDurability()) {
            player.getInventory().setItem(hand, null);
            player.playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 1.0F, 1.0F);
            return;
        }
        rod.setItemMeta(meta);
        player.getInventory().setItem(hand, rod);
    }

    private void recordCatch(Player player, String key, String name, double weight, double exp) {
        int[] lv = data.recordCatch(player.getUniqueId(), key, name, weight, levelsEnabled ? exp : 0, levels);
        if (levelsEnabled && lv[1] > lv[0]) {
            String levelName = levels.name(lv[1]);
            if (levelUpMessage != null && !levelUpMessage.isEmpty()) {
                player.sendMessage(MM.deserialize(levelUpMessage.replace("%level_name%", levelName)));
            }
            for (int l = lv[0] + 1; l <= lv[1]; l++) {
                List<String> cmds = levels.rewards.get(l);
                if (cmds == null) {
                    continue;
                }
                String pn = player.getName();
                for (String c : cmds) {
                    Tasks.global(plugin, () -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), c.replace("%player%", pn)));
                }
            }
        }
    }

    private void showSummary(Location at, String name, double weight, double price, long ms) {
        if (summaryLines.isEmpty() || at == null || !Bukkit.isOwnedByCurrentRegion(at)) {
            return;
        }
        String w = fmt(weight);
        String p = fmt(price);
        String time = String.format(Locale.US, "%.1fs", ms / 1000.0D);
        List<String> out = new ArrayList<>();
        for (String line : summaryLines) {
            if ((line.contains("%weight%") && weight <= 0) || (line.contains("%price%") && price <= 0)) {
                continue;
            }
            String n = name == null ? "" : (name.contains("§") ? MM.serialize(LEGACY.deserialize(name)) : name);
            out.add(line.replace("%name%", n).replace("%weight%", w).replace("%price%", p).replace("%duration%", time));
        }
        Component text = MM.deserialize(String.join("<newline>", out));
        Location loc = at.clone().add(0, 1.2D, 0);
        TextDisplay display = at.getWorld().spawn(loc, TextDisplay.class, d -> {
            d.text(text);
            d.setBillboard(Display.Billboard.CENTER);
            d.setPersistent(false);
            d.setBackgroundColor(org.bukkit.Color.fromARGB(0, 0, 0, 0));
            d.setShadowed(true);
        });
        Tasks.entityLater(plugin, display, display::remove, Math.max(1, summaryTicks));
    }

    static String fmt(double v) {
        if (v == Math.rint(v)) {
            return String.valueOf((long) v);
        }
        return String.format(Locale.US, "%.2f", v).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    private void title(Player player, String main, String sub) {
        player.showTitle(Title.title(MM.deserialize(main == null ? "" : main), MM.deserialize(sub == null ? "" : sub),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(900), Duration.ofMillis(300))));
    }

    private void sound(Player player, String name, float pitch) {
        if (name == null || name.isBlank() || name.equalsIgnoreCase("none")) {
            return;
        }
        try {
            player.playSound(player.getLocation(), Sound.valueOf(name.toUpperCase(Locale.ROOT)), 1.0F, pitch);
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("Nieznany dzwiek: " + name);
        }
    }

    public String displayName(ItemStack stack) {
        ItemMeta meta = stack.getItemMeta();
        if (meta == null || !meta.hasDisplayName()) {
            return null;
        }
        return LEGACY.serialize(meta.displayName());
    }

    public File dataFile() {
        return new File(plugin.getDataFolder(), "wedkarze.yml");
    }
}
