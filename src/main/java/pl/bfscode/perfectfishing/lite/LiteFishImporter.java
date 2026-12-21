package pl.bfscode.perfectfishing.lite;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Logger;

/**
 * Jednorazowy import statystyk i poziomow z LiteFish (plugins/LiteFish/data/players/*.yml).
 * Ponowny import nie dubluje danych (AnglerData#applyImport).
 */
public final class LiteFishImporter {

    public static final class Result {
        public int files;
        public int imported;
        public int skippedEmpty;
        public int errors;
        public long caught;
        public long millis;
    }

    private final AnglerData data;
    private final Map<String, LiteFishConverter.Target> mapping;
    private final AnglerData.Levels levels;
    private final Logger log;

    public LiteFishImporter(AnglerData data, Map<String, LiteFishConverter.Target> mapping, AnglerData.Levels levels, Logger log) {
        this.data = data;
        this.mapping = mapping;
        this.levels = levels;
        this.log = log;
    }

    /** Klucz ryby w PerfectFishing dla id LiteFish (ryby EMF: rarity/fish, lawa i inne: litefish/id). */
    public String keyFor(String lfId) {
        LiteFishConverter.Target t = mapping.get(lfId);
        return t != null ? t.key() : "litefish/" + lfId;
    }

    /** Wolac asynchronicznie. */
    public Result run(File dir, Consumer<String> progress) {
        Result res = new Result();
        long start = System.currentTimeMillis();
        mapping.forEach((id, t) -> data.putFishName(t.key(), legacyName(t)));
        File[] files = dir.listFiles((d, n) -> n.endsWith(".yml") && !n.equals("leaderboard.yml"));
        if (files == null) {
            progress.accept("Brak katalogu " + dir);
            return res;
        }
        for (File f : files) {
            res.files++;
            UUID id;
            try {
                id = UUID.fromString(f.getName().substring(0, f.getName().length() - 4));
            } catch (IllegalArgumentException e) {
                continue;
            }
            try {
                YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
                AnglerData.Snapshot s = new AnglerData.Snapshot();
                s.caught = (int) Math.round(y.getDouble("caught"));
                s.failed = (int) Math.round(y.getDouble("failed_caught"));
                s.sumWeight = y.getDouble("sum_weight");
                int level = (int) Math.round(y.getDouble("level_system.level"));
                double exp = y.getDouble("level_system.experience");
                s.expTotal = levels.expTotalFor(level, exp);
                Map<String, Double> max = new HashMap<>();
                ConfigurationSection drops = y.getConfigurationSection("drops");
                if (drops != null) {
                    for (String lfId : drops.getKeys(false)) {
                        String key = keyFor(lfId);
                        int count = (int) Math.round(drops.getDouble(lfId + ".count"));
                        double mw = drops.getDouble(lfId + ".max_weight");
                        s.counts.merge(key, count, Integer::sum);
                        if (mw > 0) {
                            max.merge(key, mw, Math::max);
                        }
                    }
                }
                if (s.caught == 0 && s.failed == 0 && s.expTotal == 0 && s.counts.isEmpty()) {
                    res.skippedEmpty++;
                    continue;
                }
                data.applyImport(id, s, max);
                res.imported++;
                res.caught += s.caught;
            } catch (RuntimeException e) {
                res.errors++;
                log.warning("Import LiteFish: blad w " + f.getName() + ": " + e);
            }
            if (res.files % 2000 == 0) {
                progress.accept("Import LiteFish: " + res.files + "/" + files.length + " plikow...");
            }
        }
        res.millis = System.currentTimeMillis() - start;
        return res;
    }

    static String legacyName(LiteFishConverter.Target t) {
        String hex = t.color == null ? "#FFFFFF" : t.color.replace("#", "");
        StringBuilder sb = new StringBuilder("§x");
        for (char c : hex.toCharArray()) {
            sb.append('§').append(c);
        }
        return sb.append(t.name).toString();
    }
}
