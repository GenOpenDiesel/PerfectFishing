package pl.bfscode.perfectfishing.lite;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Dane wedkarzy jak w LiteFish (data/players): zlowione, nieudane, laczna waga,
 * doswiadczenie poziomu i rekordy per ryba. Plik wedkarze.yml.
 * Wszystkie metody synchronizowane - wolane z roznych watkow regionow.
 */
public final class AnglerData {

    public static final class FishRecord {
        public int count;
        public double maxWeight;
    }

    public static final class Snapshot {
        public int caught;
        public int failed;
        public double sumWeight;
        public double expTotal;
        public final Map<String, Integer> counts = new HashMap<>();
    }

    public static final class Profile {
        public int caught;
        public int failed;
        public double sumWeight;
        public double expTotal;
        public final Map<String, FishRecord> fish = new HashMap<>();
        public Snapshot litefish;
    }

    public static final class TopEntry {
        public final UUID owner;
        public final String fishKey;
        public final double value;

        TopEntry(UUID owner, String fishKey, double value) {
            this.owner = owner;
            this.fishKey = fishKey;
            this.value = value;
        }
    }

    private final File file;
    private final Logger log;
    private final Map<UUID, Profile> profiles = new HashMap<>();
    /** klucz ryby -> nazwa do topki (legacy, z kolorem). */
    private final Map<String, String> fishNames = new HashMap<>();
    private boolean dirty;
    private boolean topDirty = true;
    private List<TopEntry> weightTop = List.of();
    private List<TopEntry> catchTop = List.of();

    public AnglerData(File file, Logger log) {
        this.file = file;
        this.log = log;
    }

    public synchronized void load() {
        profiles.clear();
        if (!file.exists()) {
            return;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection names = y.getConfigurationSection("nazwy-ryb");
        if (names != null) {
            for (String k : names.getKeys(false)) {
                fishNames.put(unescape(k), names.getString(k));
            }
        }
        ConfigurationSection ps = y.getConfigurationSection("gracze");
        if (ps == null) {
            return;
        }
        for (String key : ps.getKeys(false)) {
            UUID id;
            try {
                id = UUID.fromString(key);
            } catch (IllegalArgumentException e) {
                continue;
            }
            ConfigurationSection s = ps.getConfigurationSection(key);
            Profile p = new Profile();
            p.caught = s.getInt("zlowione");
            p.failed = s.getInt("nieudane");
            p.sumWeight = s.getDouble("laczna-waga");
            p.expTotal = s.getDouble("exp");
            ConfigurationSection f = s.getConfigurationSection("ryby");
            if (f != null) {
                for (String fk : f.getKeys(false)) {
                    FishRecord r = new FishRecord();
                    r.count = f.getInt(fk + ".ilosc");
                    r.maxWeight = f.getDouble(fk + ".max");
                    p.fish.put(unescape(fk), r);
                }
            }
            ConfigurationSection lf = s.getConfigurationSection("import-litefish");
            if (lf != null) {
                Snapshot sn = new Snapshot();
                sn.caught = lf.getInt("zlowione");
                sn.failed = lf.getInt("nieudane");
                sn.sumWeight = lf.getDouble("laczna-waga");
                sn.expTotal = lf.getDouble("exp");
                ConfigurationSection c = lf.getConfigurationSection("ryby");
                if (c != null) {
                    for (String fk : c.getKeys(false)) {
                        sn.counts.put(unescape(fk), c.getInt(fk));
                    }
                }
                p.litefish = sn;
            }
            profiles.put(id, p);
        }
        topDirty = true;
    }

    /** Buduje YAML pod blokada; zapis na dysk robi wolajacy (najlepiej async). */
    public synchronized YamlConfiguration snapshotYaml() {
        YamlConfiguration y = new YamlConfiguration();
        fishNames.forEach((k, v) -> y.set("nazwy-ryb." + escape(k), v));
        profiles.forEach((id, p) -> {
            String b = "gracze." + id + ".";
            y.set(b + "zlowione", p.caught);
            y.set(b + "nieudane", p.failed);
            y.set(b + "laczna-waga", round(p.sumWeight));
            y.set(b + "exp", round(p.expTotal));
            p.fish.forEach((k, r) -> {
                y.set(b + "ryby." + escape(k) + ".ilosc", r.count);
                y.set(b + "ryby." + escape(k) + ".max", round(r.maxWeight));
            });
            if (p.litefish != null) {
                Snapshot sn = p.litefish;
                y.set(b + "import-litefish.zlowione", sn.caught);
                y.set(b + "import-litefish.nieudane", sn.failed);
                y.set(b + "import-litefish.laczna-waga", round(sn.sumWeight));
                y.set(b + "import-litefish.exp", round(sn.expTotal));
                sn.counts.forEach((k, c) -> y.set(b + "import-litefish.ryby." + escape(k), c));
            }
        });
        dirty = false;
        return y;
    }

    public synchronized boolean isDirty() {
        return dirty;
    }

    public void save(YamlConfiguration y) {
        try {
            File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
            y.save(tmp);
            java.nio.file.Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            log.warning("Nie mozna zapisac " + file.getName() + ": " + e.getMessage());
        }
    }

    private static String escape(String key) {
        return key.replace('.', '\u00b7');
    }

    private static String unescape(String key) {
        return key.replace('\u00b7', '.');
    }

    private static double round(double v) {
        return Math.round(v * 100.0D) / 100.0D;
    }

    private Profile profile(UUID id) {
        return profiles.computeIfAbsent(id, k -> new Profile());
    }

    /** Zwraca poziom przed i po (do komunikatu o awansie). */
    public synchronized int[] recordCatch(UUID id, String fishKey, String fishName, double weight, double exp, Levels levels) {
        Profile p = profile(id);
        int before = levels.levelOf(p.expTotal);
        p.caught++;
        if (fishKey != null) {
            FishRecord r = p.fish.computeIfAbsent(fishKey, k -> new FishRecord());
            r.count++;
            if (weight > r.maxWeight) {
                r.maxWeight = weight;
            }
            if (fishName != null && !fishName.isBlank()) {
                fishNames.put(fishKey, fishName);
            }
        }
        if (weight > 0) {
            p.sumWeight += weight;
        }
        p.expTotal += Math.max(0, exp);
        dirty = true;
        topDirty = true;
        return new int[]{before, levels.levelOf(p.expTotal)};
    }

    public synchronized void recordFail(UUID id) {
        profile(id).failed++;
        dirty = true;
    }

    public synchronized Profile get(UUID id) {
        return profiles.get(id);
    }

    public synchronized int size() {
        return profiles.size();
    }

    public synchronized void putFishName(String key, String name) {
        if (name != null && !fishNames.containsKey(key)) {
            fishNames.put(key, name);
        }
    }

    public synchronized String fishName(String key) {
        return fishNames.getOrDefault(key, key);
    }

    /**
     * Import z LiteFish. Powtorny import nie dubluje: odejmuje poprzednio zaimportowane wartosci
     * i dodaje nowe, wiec wlasne polowy po zmianie pluginu zostaja.
     */
    public synchronized void applyImport(UUID id, Snapshot fresh, Map<String, Double> maxWeights) {
        Profile p = profile(id);
        Snapshot old = p.litefish;
        if (old != null) {
            p.caught -= old.caught;
            p.failed -= old.failed;
            p.sumWeight -= old.sumWeight;
            p.expTotal -= old.expTotal;
            old.counts.forEach((k, c) -> {
                FishRecord r = p.fish.get(k);
                if (r != null) {
                    r.count = Math.max(0, r.count - c);
                }
            });
        }
        p.caught = Math.max(0, p.caught) + fresh.caught;
        p.failed = Math.max(0, p.failed) + fresh.failed;
        p.sumWeight = Math.max(0, p.sumWeight) + fresh.sumWeight;
        p.expTotal = Math.max(0, p.expTotal) + fresh.expTotal;
        fresh.counts.forEach((k, c) -> p.fish.computeIfAbsent(k, x -> new FishRecord()).count += c);
        maxWeights.forEach((k, w) -> {
            FishRecord r = p.fish.computeIfAbsent(k, x -> new FishRecord());
            if (w > r.maxWeight) {
                r.maxWeight = w;
            }
        });
        p.litefish = fresh;
        dirty = true;
        topDirty = true;
    }

    private void rebuildTop() {
        List<TopEntry> w = new ArrayList<>();
        List<TopEntry> c = new ArrayList<>();
        profiles.forEach((id, p) -> {
            // jak LiteFish: jeden wpis na gracza - jego najciezsza ryba
            String bestKey = null;
            double best = 0;
            for (Map.Entry<String, FishRecord> e : p.fish.entrySet()) {
                if (e.getValue().maxWeight > best) {
                    best = e.getValue().maxWeight;
                    bestKey = e.getKey();
                }
            }
            if (bestKey != null) {
                w.add(new TopEntry(id, bestKey, best));
            }
            if (p.caught > 0) {
                c.add(new TopEntry(id, null, p.caught));
            }
        });
        Comparator<TopEntry> cmp = Comparator.comparingDouble((TopEntry e) -> e.value).reversed();
        w.sort(cmp);
        c.sort(cmp);
        weightTop = List.copyOf(w.subList(0, Math.min(100, w.size())));
        catchTop = List.copyOf(c.subList(0, Math.min(100, c.size())));
        topDirty = false;
    }

    public synchronized List<TopEntry> weightTop() {
        if (topDirty) {
            rebuildTop();
        }
        return weightTop;
    }

    public synchronized List<TopEntry> catchTop() {
        if (topDirty) {
            rebuildTop();
        }
        return catchTop;
    }

    public synchronized double maxWeight(UUID id) {
        Profile p = profiles.get(id);
        if (p == null) {
            return 0;
        }
        double m = 0;
        for (FishRecord r : p.fish.values()) {
            m = Math.max(m, r.maxWeight);
        }
        return m;
    }

    /** Progi poziomow (need_exp z LiteFish levels.yml - przyrost na kolejny poziom). */
    public static final class Levels {
        public final List<String> names = new ArrayList<>();
        public final List<Double> need = new ArrayList<>();
        public final Map<Integer, List<String>> rewards = new LinkedHashMap<>();

        public int levelOf(double expTotal) {
            int level = 0;
            double rest = expTotal;
            for (int i = 1; i < need.size(); i++) {
                if (rest >= need.get(i)) {
                    rest -= need.get(i);
                    level = i;
                } else {
                    break;
                }
            }
            return level;
        }

        public double expInLevel(double expTotal) {
            double rest = expTotal;
            int level = levelOf(expTotal);
            for (int i = 1; i <= level; i++) {
                rest -= need.get(i);
            }
            return rest;
        }

        public double expTotalFor(int level, double expInLevel) {
            double total = expInLevel;
            for (int i = 1; i <= level && i < need.size(); i++) {
                total += need.get(i);
            }
            return total;
        }

        public double needForNext(int level) {
            return level + 1 < need.size() ? need.get(level + 1) : 0;
        }

        public String name(int level) {
            if (names.isEmpty()) {
                return String.valueOf(level);
            }
            return names.get(Math.max(0, Math.min(level, names.size() - 1)));
        }
    }
}
