package pl.bfscode.perfectfishing.lite;

import org.bukkit.configuration.ConfigurationSection;

/** Wyglad i parametry minigry (odpowiednik core/minigames/*.yml z LiteFish). */
public final class GameStyle {

    public final int size;
    public final int ticksPerStep;
    public final int lives;
    public final String targetScore;
    public final String target;
    public final String hook;
    public final String hookOnTarget;
    public final String line;
    public final String progress;
    public final String progressEmpty;
    public final String lifeIcon;

    private GameStyle(ConfigurationSection s, GameStyle def) {
        this.size = s == null ? def.size : s.getInt("size", def.size);
        this.ticksPerStep = s == null ? def.ticksPerStep : s.getInt("speed-ticks", def.ticksPerStep);
        this.lives = s == null ? def.lives : s.getInt("lives", def.lives);
        this.targetScore = s == null ? def.targetScore : s.getString("target-score", def.targetScore);
        this.target = str(s, "visual.target", def.target);
        this.hook = str(s, "visual.hook", def.hook);
        this.hookOnTarget = s != null && s.isString("visual.hook-on-target") ? s.getString("visual.hook-on-target") : def.hookOnTarget;
        this.line = str(s, "visual.line", def.line);
        this.progress = str(s, "visual.progress", def.progress);
        this.progressEmpty = str(s, "visual.progress-empty", def.progressEmpty);
        this.lifeIcon = str(s, "visual.life", def.lifeIcon);
    }

    private GameStyle(int size, int ticksPerStep, int lives, String targetScore, String target, String hook,
                      String hookOnTarget, String line, String progress, String progressEmpty, String lifeIcon) {
        this.size = size;
        this.ticksPerStep = ticksPerStep;
        this.lives = lives;
        this.targetScore = targetScore;
        this.target = target;
        this.hook = hook;
        this.hookOnTarget = hookOnTarget;
        this.line = line;
        this.progress = progress;
        this.progressEmpty = progressEmpty;
        this.lifeIcon = lifeIcon;
    }

    private static String str(ConfigurationSection s, String path, String def) {
        return s == null ? def : s.getString(path, def);
    }

    /** dot_style z LiteFish (woda). */
    public static final GameStyle WATER_DEFAULT = new GameStyle(10, 5, 2, "2-4",
            "<#FF5858>●", "<#2052FF>●", null, "<#96D0FF>●", "<#2052FF>●", "<dark_gray>●", "<#2052FF>\uD83C\uDFA3");

    /** dot_style_lava z LiteFish. */
    public static final GameStyle LAVA_DEFAULT = new GameStyle(10, 5, 2, "1",
            "<#FF0202>●", "<#FF763A>●", null, "<#A87566>●", "<#E61B9A>●", "<dark_gray>●", "<#FF763A>\uD83D\uDD25");

    public static GameStyle load(ConfigurationSection s, GameStyle def) {
        return new GameStyle(s, def);
    }
}
