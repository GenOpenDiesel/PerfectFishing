package pl.bfscode.perfectfishing.lite;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Logger;

/** Lup z lowienia w lawie: rzadkosci z szansa, w rzadkosci przedmioty z waga (jak kategoria Lava Fishing z LiteFish). */
public final class LavaLoot {

    public static final class Entry {
        public final String id;
        public final Material material;
        public final Range amount;
        public final double weight;
        public final int health;
        public final double exp;
        public final String rarityName;

        Entry(String id, Material material, Range amount, double weight, int health, double exp, String rarityName) {
            this.id = id;
            this.material = material;
            this.amount = amount;
            this.weight = weight;
            this.health = health;
            this.exp = exp;
            this.rarityName = rarityName;
        }

        public ItemStack create() {
            return new ItemStack(material, Math.max(1, amount.randomInt()));
        }
    }

    private static final class Rarity {
        final String name;
        final double chance;
        final List<Entry> entries = new ArrayList<>();

        Rarity(String name, double chance) {
            this.name = name;
            this.chance = chance;
        }
    }

    private final List<Rarity> rarities = new ArrayList<>();

    public static LavaLoot load(List<Map<?, ?>> list, Logger log) {
        LavaLoot loot = new LavaLoot();
        if (list == null) {
            return loot;
        }
        for (Map<?, ?> r : list) {
            String name = String.valueOf(r.get("name"));
            double chance = toDouble(r.get("chance"), 0);
            Rarity rarity = new Rarity(name, chance);
            Object items = r.get("items");
            if (items instanceof List<?> l) {
                for (Object o : l) {
                    if (!(o instanceof Map<?, ?> m)) {
                        continue;
                    }
                    Material mat = Material.matchMaterial(String.valueOf(m.get("material")));
                    if (mat == null) {
                        log.warning("lava-fishing.loot: nieznany material " + m.get("material"));
                        continue;
                    }
                    String id = m.get("id") == null ? mat.name() : String.valueOf(m.get("id"));
                    Object amountObj = m.get("amount");
                    rarity.entries.add(new Entry(id, mat, Range.parse(amountObj == null ? "1" : String.valueOf(amountObj), 1),
                            toDouble(m.get("weight"), 1), (int) toDouble(m.get("health"), 1), toDouble(m.get("exp"), 0), name));
                }
            }
            if (!rarity.entries.isEmpty()) {
                loot.rarities.add(rarity);
            }
        }
        return loot;
    }

    private static double toDouble(Object o, double def) {
        if (o instanceof Number n) {
            return n.doubleValue();
        }
        if (o == null) {
            return def;
        }
        try {
            return Double.parseDouble(String.valueOf(o));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public boolean isEmpty() {
        return rarities.isEmpty();
    }

    public Entry roll() {
        if (rarities.isEmpty()) {
            return null;
        }
        double total = 0;
        for (Rarity r : rarities) {
            total += Math.max(0, r.chance);
        }
        Rarity chosen = rarities.get(0);
        if (total > 0) {
            double x = ThreadLocalRandom.current().nextDouble(total);
            for (Rarity r : rarities) {
                x -= Math.max(0, r.chance);
                if (x < 0) {
                    chosen = r;
                    break;
                }
            }
        }
        double sum = 0;
        for (Entry e : chosen.entries) {
            sum += Math.max(0, e.weight);
        }
        if (sum <= 0) {
            return chosen.entries.get(ThreadLocalRandom.current().nextInt(chosen.entries.size()));
        }
        double x = ThreadLocalRandom.current().nextDouble(sum);
        for (Entry e : chosen.entries) {
            x -= Math.max(0, e.weight);
            if (x < 0) {
                return e;
            }
        }
        return chosen.entries.get(chosen.entries.size() - 1);
    }
}
