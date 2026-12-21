package pl.bfscode.perfectfishing.lite;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.util.List;

/**
 * Placeholdery zgodne z LiteFish (%lfish_...%), zeby hologramy i Topper dzialaly bez zmian:
 * caught, failed, treasures, level, level_name, level_exp, level_need, max_weight,
 * max_weight_N_name|fishname|weight, max_catch_N_name|amount.
 */
public final class LfishExpansion extends PlaceholderExpansion {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('§').hexColors().useUnusualXRepeatedCharacterHexFormat().build();

    private final LiteFishing fishing;
    private final String identifier;
    private final String version;

    public LfishExpansion(LiteFishing fishing, String identifier, String version) {
        this.fishing = fishing;
        this.identifier = identifier;
        this.version = version;
    }

    @Override
    public String getIdentifier() {
        return identifier;
    }

    @Override
    public String getAuthor() {
        return "BFSCode";
    }

    @Override
    public String getVersion() {
        return version;
    }

    @Override
    public boolean persist() {
        return true;
    }

    public static String levelName(AnglerData.Levels levels, int level) {
        return LEGACY.serialize(MiniMessage.miniMessage().deserialize(levels.name(level)));
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        String p = params.toLowerCase(java.util.Locale.ROOT);
        AnglerData data = fishing.data();
        AnglerData.Levels levels = fishing.levels();

        if (p.startsWith("max_weight_") || p.startsWith("max_catch_")) {
            String[] parts = p.split("_");
            if (parts.length < 4) {
                return "";
            }
            int pos;
            try {
                pos = Integer.parseInt(parts[2]) - 1;
            } catch (NumberFormatException e) {
                return "";
            }
            boolean weight = parts[1].equals("weight");
            List<AnglerData.TopEntry> top = weight ? data.weightTop() : data.catchTop();
            if (pos < 0 || pos >= top.size()) {
                return "";
            }
            AnglerData.TopEntry e = top.get(pos);
            switch (parts[3]) {
                case "name": {
                    OfflinePlayer op = Bukkit.getOfflinePlayer(e.owner);
                    return op.getName() == null ? e.owner.toString() : op.getName();
                }
                case "fishname":
                    return e.fishKey == null ? "" : data.fishName(e.fishKey);
                case "weight":
                case "amount":
                    return LiteFishing.fmt(e.value);
                default:
                    return "";
            }
        }

        if (player == null) {
            return "";
        }
        AnglerData.Profile prof = data.get(player.getUniqueId());
        double exp = prof == null ? 0 : prof.expTotal;
        int level = levels.levelOf(exp);
        switch (p) {
            case "caught":
                return String.valueOf(prof == null ? 0 : prof.caught);
            case "failed":
                return String.valueOf(prof == null ? 0 : prof.failed);
            case "treasures":
                return "0";
            case "sum_weight":
                return LiteFishing.fmt(prof == null ? 0 : prof.sumWeight);
            case "max_weight":
                return LiteFishing.fmt(data.maxWeight(player.getUniqueId()));
            case "level":
                return String.valueOf(level);
            case "level_name":
                return levelName(levels, level);
            case "level_exp":
                return LiteFishing.fmt(levels.expInLevel(exp));
            case "level_need":
                return LiteFishing.fmt(levels.needForNext(level));
            case "vanilla_mode":
                return "off";
            default:
                return "";
        }
    }
}
