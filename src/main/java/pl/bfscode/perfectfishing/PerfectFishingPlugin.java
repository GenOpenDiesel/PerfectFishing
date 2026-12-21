package pl.bfscode.perfectfishing;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import pl.bfscode.perfectfishing.lite.AnglerData;
import pl.bfscode.perfectfishing.lite.EmfBridge;
import pl.bfscode.perfectfishing.lite.LfishCommand;
import pl.bfscode.perfectfishing.lite.LfishExpansion;
import pl.bfscode.perfectfishing.lite.LiteFishConverter;
import pl.bfscode.perfectfishing.lite.LiteFishImporter;
import pl.bfscode.perfectfishing.lite.LiteFishing;
import pl.bfscode.perfectfishing.util.Tasks;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class PerfectFishingPlugin extends JavaPlugin implements Listener {

    private static final long CATCH_BLOCK_MS = 2500L;

    private final Map<UUID, Challenge> challenges = new ConcurrentHashMap<>();
    private final Map<UUID, Long> blockedCatches = new ConcurrentHashMap<>();
    private final Map<UUID, PlayerStats> stats = new ConcurrentHashMap<>();
    private final Map<UUID, Detector> detectors = new ConcurrentHashMap<>();
    private final Map<UUID, ExploitState> exploitStates = new ConcurrentHashMap<>();
    private final Random random = new Random();
    private File statsFile;
    private FileConfiguration statsConfig;
    private int unsavedStats;

    // EvenMoreFish (etf) integration. Resolved lazily: null = not looked up yet.
    // When EvenMoreFish is installed, a player who ran /emf toggle to disable
    // custom fishing stores a "fish-disabled" BOOLEAN in their PersistentData.
    // We read that key directly so we need neither an EMF dependency nor
    // reflection into EMF classes - the namespace comes from the live plugin.
    private Boolean emfLookedUp;
    private NamespacedKey emfFishDisabledKey;

    private boolean enabled;
    private double chancePercent;
    private int statsSaveEvery;
    private int barLength;
    private int targetWidth;
    private int maxTicks;
    private int updatePeriodTicks;
    private boolean randomTarget;
    private String title;
    private String successTitle;
    private String failTitle;
    private String successSubtitle;
    private String failSubtitle;
    private String successSound;
    private String failSound;

    private boolean acEnabled;
    private int acMinSamples;
    private int acWindowSize;
    private double acMaxSuccessRate;
    private double acMinReactionStddevMs;
    private long acHumanFloorMs;
    private double acMaxInstantFraction;
    private boolean acRequireBoth;
    private long acAlertCooldownMs;
    private boolean acNotifyStaff;
    private boolean acLogToFile;
    private java.util.List<String> acCommands;

    private boolean exEnabled;
    private boolean exLogToFile;
    private boolean exNotifyStaff;
    private long exAlertCooldownMs;
    private int exSpamThreshold;

    private EmfBridge emf;
    private AnglerData anglers;
    private LiteFishConverter converter;
    private LiteFishing lite;
    private ScheduledTask anglerSaveTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        // Starsze configi (1.2.x) dostaja nowe sekcje 1.3.0 (tryb litefish, lawa, poziomy, konwersja).
        getConfig().options().copyDefaults(true);
        saveConfig();
        loadStats();
        loadSettings();
        emf = new EmfBridge(getLogger());
        anglers = new AnglerData(new File(getDataFolder(), "wedkarze.yml"), getLogger());
        anglers.load();
        converter = new LiteFishConverter(this, emf);
        converter.load(getConfig().getConfigurationSection("konwersja"));
        lite = new LiteFishing(this, emf, anglers, converter);
        lite.load(getConfig());
        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getPluginManager().registerEvents(lite, this);
        Bukkit.getPluginManager().registerEvents(converter, this);
        org.bukkit.command.PluginCommand lfish = getCommand("lfish");
        if (lfish != null) {
            LfishCommand cmd = new LfishCommand(lite);
            lfish.setExecutor(cmd);
            lfish.setTabCompleter(cmd);
        }
        anglerSaveTask = Tasks.asyncTimer(this, this::saveAnglersIfDirty, 60L, 60L);
        registerPlaceholders();
        getLogger().info("PerfectFishing enabled (tryb minigry: " + (liteMode() ? "litefish" : "classic")
                + ", wedkarzy: " + anglers.size() + ", mapa LiteFish: " + converter.mapping().size() + ").");
    }

    @Override
    public void onDisable() {
        challenges.values().forEach(Challenge::cancelTask);
        challenges.clear();
        blockedCatches.clear();
        detectors.clear();
        saveStats();
        if (lite != null) {
            lite.shutdown();
        }
        Tasks.cancel(anglerSaveTask);
        if (anglers != null) {
            anglers.save(anglers.snapshotYaml());
        }
    }

    private void saveAnglersIfDirty() {
        if (anglers.isDirty()) {
            anglers.save(anglers.snapshotYaml());
        }
    }

    private boolean liteMode() {
        return lite != null && lite.isEnabled();
    }

    /** Klik w minigrze LiteFish - do wykrywania makr (reakcja od wejscia znacznika na cel, -1 = pudlo). */
    public void feedMinigameClick(Player player, long reactionMs, boolean hit) {
        if (reactionMs >= 0) {
            feedDetector(player, reactionMs, hit);
        }
    }

    public void recordMinigameResult(UUID playerId, boolean success) {
        if (success) {
            recordSuccess(playerId);
        } else {
            recordFail(playerId);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length >= 1 && !sender.hasPermission("perfectfishing.admin")) {
            sender.sendMessage(ChatColor.RED + "Brak permisji.");
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            reloadConfig();
            loadSettings();
            converter.load(getConfig().getConfigurationSection("konwersja"));
            lite.load(getConfig());
            sender.sendMessage(ChatColor.GREEN + "PerfectFishing przeladowany.");
            return true;
        }
        if (args.length >= 1 && args[0].equalsIgnoreCase("konwertuj")) {
            return commandConvert(sender, label, args);
        }
        if (args.length >= 1 && args[0].equalsIgnoreCase("konwertuj-blok")) {
            return commandConvertBlock(sender, label, args);
        }
        if (args.length >= 1 && args[0].equalsIgnoreCase("import-litefish")) {
            return commandImport(sender, args);
        }

        sender.sendMessage(ChatColor.YELLOW + "/" + label + " reload");
        sender.sendMessage(ChatColor.YELLOW + "/" + label + " konwertuj <gracz|all-online>" + ChatColor.GRAY + " - ryby LiteFish -> EvenMoreFish");
        sender.sendMessage(ChatColor.YELLOW + "/" + label + " konwertuj-blok <swiat> <x> <y> <z>" + ChatColor.GRAY + " - pojemnik na mapie");
        sender.sendMessage(ChatColor.YELLOW + "/" + label + " import-litefish [katalog]" + ChatColor.GRAY + " - statystyki i poziomy z LiteFish");
        return true;
    }

    private boolean commandConvert(CommandSender sender, String label, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(ChatColor.YELLOW + "/" + label + " konwertuj <gracz|all-online>");
            return true;
        }
        if (!emf.isAvailable()) {
            sender.sendMessage(ChatColor.RED + "EvenMoreFish nie jest wlaczony - nie ma na co konwertowac.");
            return true;
        }
        java.util.List<Player> targets = new java.util.ArrayList<>();
        if (args[1].equalsIgnoreCase("all-online")) {
            targets.addAll(Bukkit.getOnlinePlayers());
        } else {
            Player p = Bukkit.getPlayerExact(args[1]);
            if (p == null) {
                sender.sendMessage(ChatColor.RED + "Gracz " + args[1] + " nie jest online (offline skonwertuje sie przy wejsciu).");
                return true;
            }
            targets.add(p);
        }
        for (Player p : targets) {
            Tasks.entity(this, p, () -> {
                int n = converter.convertPlayer(p, "komenda");
                if (n == 0) {
                    getLogger().info("Konwersja LiteFish -> EMF: " + p.getName() + " (komenda): 0 szt.");
                }
                sender.sendMessage(ChatColor.GREEN + "Konwersja " + p.getName() + ": " + n + " szt.");
            });
        }
        sender.sendMessage(ChatColor.GREEN + "Zlecono konwersje dla " + targets.size()
                + " graczy (wynik w logu i plugins/PerfectFishing/konwersja.log).");
        return true;
    }

    /** Pojemnik na mapie (skrzynia, beczka, shulker...) - /pfish konwertuj-blok <swiat> <x> <y> <z>. */
    private boolean commandConvertBlock(CommandSender sender, String label, String[] args) {
        if (args.length < 5) {
            sender.sendMessage(ChatColor.YELLOW + "/" + label + " konwertuj-blok <swiat> <x> <y> <z>");
            return true;
        }
        org.bukkit.World world = Bukkit.getWorld(args[1]);
        if (world == null) {
            sender.sendMessage(ChatColor.RED + "Nie ma swiata " + args[1]);
            return true;
        }
        int x;
        int y;
        int z;
        try {
            x = Integer.parseInt(args[2]);
            y = Integer.parseInt(args[3]);
            z = Integer.parseInt(args[4]);
        } catch (NumberFormatException e) {
            sender.sendMessage(ChatColor.RED + "Zle wspolrzedne.");
            return true;
        }
        org.bukkit.Location loc = new org.bukkit.Location(world, x, y, z);
        Tasks.region(this, loc, () -> {
            String where = "blok " + world.getName() + " " + x + " " + y + " " + z;
            if (!(loc.getBlock().getState() instanceof org.bukkit.block.Container container)) {
                getLogger().info("Konwersja " + where + ": to nie jest pojemnik.");
                return;
            }
            int n = converter.convertInventory(container.getInventory());
            converter.report(sender.getName(), where, n);
        });
        sender.sendMessage(ChatColor.GREEN + "Zlecono konwersje bloku (wynik w logu).");
        return true;
    }

    private boolean commandImport(CommandSender sender, String[] args) {
        File dir = args.length >= 2 ? new File(args[1])
                : new File(getDataFolder().getParentFile(), "LiteFish/data/players");
        if (!dir.isDirectory()) {
            sender.sendMessage(ChatColor.RED + "Brak katalogu " + dir.getPath());
            return true;
        }
        sender.sendMessage(ChatColor.YELLOW + "Import LiteFish z " + dir.getPath() + " ruszyl w tle (wynik w logu).");
        LiteFishImporter importer = new LiteFishImporter(anglers, converter.mapping(), lite.levels(), getLogger());
        Tasks.async(this, () -> {
            LiteFishImporter.Result r = importer.run(dir, msg -> getLogger().info(msg));
            anglers.save(anglers.snapshotYaml());
            String msg = "Import LiteFish zakonczony: plikow " + r.files + ", zaimportowano " + r.imported
                    + " graczy (zlowione razem " + r.caught + "), pustych pominieto " + r.skippedEmpty
                    + ", bledow " + r.errors + ", " + r.millis + " ms.";
            getLogger().info(msg);
            if (sender instanceof Player p) {
                Tasks.entity(this, p, () -> p.sendMessage(ChatColor.GREEN + msg));
            } else {
                sender.sendMessage(msg);
            }
        });
        return true;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFishBite(PlayerFishEvent event) {
        if (!enabled || liteMode() || event.getState() != PlayerFishEvent.State.BITE) {
            return;
        }

        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();

        // Only run the minigame when the player has EvenMoreFish custom fishing
        // toggled ON. If they used /emf toggle to turn it off, they fish the
        // vanilla way with no timing bar. Drop any residual challenge too so a
        // toggle mid-session can never leave a task running.
        if (isEmfFishingDisabled(player)) {
            Challenge stale = challenges.remove(uuid);
            if (stale != null) {
                stale.cancelTask();
            }
            return;
        }

        // Always clear any leftover challenge from a previous bite before we
        // decide whether this bite starts a new one, otherwise a failed chance
        // roll would leave the old challenge (and its task) running.
        Challenge previous = challenges.remove(uuid);
        if (previous != null) {
            previous.cancelTask();
        }
        // A fresh bite ends any residual-fish spam burst from the last attempt.
        resetExploitStreak(uuid);

        if (random.nextDouble() * 100.0D >= chancePercent) {
            return;
        }

        int safeTargetWidth = Math.max(1, Math.min(targetWidth, barLength));
        int targetStart = randomTarget
                ? random.nextInt(Math.max(1, barLength - safeTargetWidth + 1))
                : Math.max(0, (barLength - safeTargetWidth) / 2);

        Challenge challenge = new Challenge(uuid, targetStart, safeTargetWidth);
        challenges.put(uuid, challenge);
        playMovingTitle(player, challenge);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onFishCatch(PlayerFishEvent event) {
        if (!enabled || liteMode() || event.getState() != PlayerFishEvent.State.CAUGHT_FISH) {
            return;
        }

        Player player = event.getPlayer();
        Challenge challenge = challenges.remove(player.getUniqueId());
        if (challenge == null) {
            if (isCatchBlocked(player.getUniqueId())) {
                cancelCatch(event);
                registerBlockedCatch(player);
            }
            return;
        }

        challenge.cancelTask();
        long reactionMs = System.currentTimeMillis() - challenge.startMillis;
        if (challenge.armed && challenge.isPerfect()) {
            recordSuccess(player.getUniqueId());
            feedDetector(player, reactionMs, true);
            sendTitle(player, successTitle, successSubtitle, 0, 16, 4);
            playConfiguredSound(player, successSound);
            return;
        }

        if (!challenge.armed) {
            // Catch landed before the bar was ever shown - the player was already
            // clicking through the bite to skip the minigame.
            logExploit(player, "INSTANT_REEL",
                    "zaciecie przed pokazaniem paska (reakcja " + Math.max(0L, reactionMs) + "ms)");
        }
        recordFail(player.getUniqueId());
        feedDetector(player, reactionMs, false);
        blockNextCatch(player.getUniqueId());
        cancelCatch(event);
        sendTitle(player, failTitle, failSubtitle, 0, 18, 6);
        playConfiguredSound(player, failSound);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onNonCatchReel(PlayerFishEvent event) {
        if (!enabled || liteMode()) {
            return;
        }
        PlayerFishEvent.State state = event.getState();
        if (state != PlayerFishEvent.State.REEL_IN
                && state != PlayerFishEvent.State.FAILED_ATTEMPT
                && state != PlayerFishEvent.State.CAUGHT_ENTITY
                && state != PlayerFishEvent.State.IN_GROUND) {
            return;
        }

        Challenge challenge = challenges.remove(event.getPlayer().getUniqueId());
        if (challenge != null) {
            challenge.cancelTask();
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        Challenge challenge = challenges.remove(uuid);
        if (challenge != null) {
            challenge.cancelTask();
        }
        detectors.remove(uuid);
        blockedCatches.remove(uuid);
        exploitStates.remove(uuid);
    }

    private void playMovingTitle(Player player, Challenge challenge) {
        TaskHandle task = scheduleRepeating(player, () -> {
            if (!player.isOnline()) {
                challenges.remove(challenge.playerId);
                challenge.cancelTask();
                return;
            }

            if (challenge.ageTicks > maxTicks) {
                challenges.remove(challenge.playerId);
                recordFail(challenge.playerId);
                feedDetector(player, -1L, false);
                blockNextCatch(challenge.playerId);
                challenge.cancelTask();
                sendTitle(player, failTitle, failSubtitle, 0, 18, 6);
                playConfiguredSound(player, failSound);
                return;
            }

            // The minigame is only "armed" once the bar has actually been shown
            // at least once. A catch that lands before this (reeling on the same
            // tick as the bite, before the marker moves) can never be a perfect.
            challenge.armed = true;
            // Advance the marker BEFORE rendering so the position we draw is the
            // exact same position isPerfect() will evaluate on a reel. Rendering
            // first and stepping afterwards left the internal marker one step
            // ahead of what the player saw, so a click on the edge of the green
            // zone was judged against the next position and wrongly failed.
            challenge.step();
            sendTitle(player, title, renderBar(challenge), 0, updatePeriodTicks + 4, 0);
        }, 0L, updatePeriodTicks);
        challenge.task = task;
    }

    private String renderBar(Challenge challenge) {
        StringBuilder builder = new StringBuilder();
        builder.append(ChatColor.DARK_GRAY).append("[");
        for (int i = 0; i < barLength; i++) {
            if (i == challenge.marker) {
                builder.append(ChatColor.YELLOW).append("|");
            } else if (challenge.isTarget(i)) {
                builder.append(ChatColor.GREEN).append("-");
            } else {
                builder.append(ChatColor.GRAY).append("-");
            }
        }
        builder.append(ChatColor.DARK_GRAY).append("]");
        return builder.toString();
    }

    private void sendTitle(Player player, String main, String sub, int fadeIn, int stay, int fadeOut) {
        player.sendTitle(color(main), color(sub), fadeIn, stay, fadeOut);
    }

    private void playConfiguredSound(Player player, String soundName) {
        if (soundName == null || soundName.isBlank() || soundName.equalsIgnoreCase("none")) {
            return;
        }
        try {
            Sound sound = Sound.valueOf(soundName.toUpperCase());
            player.playSound(player.getLocation(), sound, 0.9f, 1.1f);
        } catch (IllegalArgumentException ignored) {
            getLogger().warning("Unknown sound in config: " + soundName);
        }
    }

    private void cancelCatch(PlayerFishEvent event) {
        event.setCancelled(true);
        event.setExpToDrop(0);
        Entity caught = event.getCaught();
        if (caught instanceof Item item) {
            item.remove();
        }
    }

    private void blockNextCatch(UUID playerId) {
        blockedCatches.put(playerId, System.currentTimeMillis() + CATCH_BLOCK_MS);
    }

    private boolean isCatchBlocked(UUID playerId) {
        Long blockedUntil = blockedCatches.get(playerId);
        if (blockedUntil == null) {
            return false;
        }
        if (blockedUntil < System.currentTimeMillis()) {
            blockedCatches.remove(playerId);
            return false;
        }
        // Keep the block active for its full duration so a fast burst of
        // clicks cannot slip a catch through after a single blocked attempt.
        // Refresh the timer so continuous spamming can never simply wait it out.
        blockedCatches.put(playerId, System.currentTimeMillis() + CATCH_BLOCK_MS);
        return true;
    }

    private TaskHandle scheduleRepeating(Player player, Runnable runnable, long delayTicks, long periodTicks) {
        io.papermc.paper.threadedregions.scheduler.ScheduledTask task =
                Tasks.entityTimer(this, player, ignored -> runnable.run(), null, delayTicks, periodTicks);
        return () -> Tasks.cancel(task);
    }

    private String color(String text) {
        return ChatColor.translateAlternateColorCodes('&', text == null ? "" : text);
    }

    private void loadSettings() {
        enabled = getConfig().getBoolean("enabled", true);
        chancePercent = clampDouble(getConfig().getDouble("chance-percent", 35.0D), 0.0D, 100.0D);
        statsSaveEvery = clamp(getConfig().getInt("stats-save-every", 25), 1, 1000);
        barLength = clamp(getConfig().getInt("bar-length", 21), 7, 41);
        targetWidth = clamp(getConfig().getInt("target-width", 3), 1, barLength);
        maxTicks = clamp(getConfig().getInt("max-ticks", 42), 10, 200);
        updatePeriodTicks = clamp(getConfig().getInt("update-period-ticks", 1), 1, 10);
        randomTarget = getConfig().getBoolean("random-target", true);
        title = getConfig().getString("messages.title", "&bZACINAJ!");
        successTitle = getConfig().getString("messages.success-title", "&aPERFECT!");
        successSubtitle = getConfig().getString("messages.success-subtitle", "&7Ryba zlowiona.");
        failTitle = getConfig().getString("messages.fail-title", "&cRYBA UCIEKLA!");
        failSubtitle = getConfig().getString("messages.fail-subtitle", "&7Nie trafiles w zielone pole.");
        successSound = getConfig().getString("sounds.success", "ENTITY_EXPERIENCE_ORB_PICKUP");
        failSound = getConfig().getString("sounds.fail", "ENTITY_ITEM_BREAK");

        acEnabled = getConfig().getBoolean("anticheat.enabled", true);
        acMinSamples = clamp(getConfig().getInt("anticheat.min-samples", 25), 5, 1000);
        acWindowSize = clamp(getConfig().getInt("anticheat.window-size", 40), acMinSamples, 1000);
        acMaxSuccessRate = clampDouble(getConfig().getDouble("anticheat.max-success-rate", 94.0D), 1.0D, 100.0D);
        acMinReactionStddevMs = clampDouble(getConfig().getDouble("anticheat.min-reaction-stddev-ms", 45.0D), 0.0D, 5000.0D);
        acHumanFloorMs = clamp(getConfig().getInt("anticheat.human-floor-ms", 120), 0, 5000);
        acMaxInstantFraction = clampDouble(getConfig().getDouble("anticheat.max-instant-fraction", 0.5D), 0.0D, 1.0D);
        acRequireBoth = getConfig().getBoolean("anticheat.require-both-signals", true);
        acAlertCooldownMs = clamp(getConfig().getInt("anticheat.alert-cooldown-seconds", 120), 0, 86400) * 1000L;
        acNotifyStaff = getConfig().getBoolean("anticheat.notify-staff", true);
        acLogToFile = getConfig().getBoolean("anticheat.log-to-file", true);
        acCommands = getConfig().getStringList("anticheat.commands");

        exEnabled = getConfig().getBoolean("exploit-logging.enabled", true);
        exLogToFile = getConfig().getBoolean("exploit-logging.log-to-file", true);
        exNotifyStaff = getConfig().getBoolean("exploit-logging.notify-staff", true);
        exAlertCooldownMs = clamp(getConfig().getInt("exploit-logging.alert-cooldown-seconds", 60), 0, 86400) * 1000L;
        exSpamThreshold = clamp(getConfig().getInt("exploit-logging.spam-threshold", 2), 1, 100);
    }

    private int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private double clampDouble(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private void loadStats() {
        statsFile = new File(getDataFolder(), "stats.yml");
        statsConfig = YamlConfiguration.loadConfiguration(statsFile);
        if (!statsConfig.isConfigurationSection("players")) {
            return;
        }

        for (String key : statsConfig.getConfigurationSection("players").getKeys(false)) {
            try {
                UUID uuid = UUID.fromString(key);
                PlayerStats playerStats = new PlayerStats();
                String path = "players." + key + ".";
                playerStats.attempts = statsConfig.getInt(path + "attempts");
                playerStats.successes = statsConfig.getInt(path + "successes");
                playerStats.fails = statsConfig.getInt(path + "fails");
                playerStats.streak = statsConfig.getInt(path + "streak");
                playerStats.bestStreak = statsConfig.getInt(path + "best-streak");
                playerStats.flags = statsConfig.getInt(path + "flags");
                playerStats.exploitAttempts = statsConfig.getInt(path + "exploit-attempts");
                stats.put(uuid, playerStats);
            } catch (IllegalArgumentException ignored) {
                getLogger().warning("Invalid UUID in stats.yml: " + key);
            }
        }
    }

    private void saveStats() {
        if (statsFile == null) {
            return;
        }
        statsConfig = new YamlConfiguration();
        stats.forEach((uuid, playerStats) -> {
            String path = "players." + uuid + ".";
            statsConfig.set(path + "attempts", playerStats.attempts);
            statsConfig.set(path + "successes", playerStats.successes);
            statsConfig.set(path + "fails", playerStats.fails);
            statsConfig.set(path + "streak", playerStats.streak);
            statsConfig.set(path + "best-streak", playerStats.bestStreak);
            statsConfig.set(path + "flags", playerStats.flags);
            statsConfig.set(path + "exploit-attempts", playerStats.exploitAttempts);
        });

        try {
            statsConfig.save(statsFile);
        } catch (IOException exception) {
            getLogger().warning("Could not save stats.yml: " + exception.getMessage());
        }
    }

    private void recordSuccess(UUID playerId) {
        PlayerStats playerStats = stats.computeIfAbsent(playerId, ignored -> new PlayerStats());
        playerStats.attempts++;
        playerStats.successes++;
        playerStats.streak++;
        playerStats.bestStreak = Math.max(playerStats.bestStreak, playerStats.streak);
        markStatsDirty();
    }

    private void recordFail(UUID playerId) {
        PlayerStats playerStats = stats.computeIfAbsent(playerId, ignored -> new PlayerStats());
        playerStats.attempts++;
        playerStats.fails++;
        playerStats.streak = 0;
        markStatsDirty();
    }

    private void markStatsDirty() {
        unsavedStats++;
        if (unsavedStats >= statsSaveEvery) {
            saveStats();
            unsavedStats = 0;
        }
    }

    private PlayerStats getStats(UUID playerId) {
        return stats.getOrDefault(playerId, PlayerStats.EMPTY);
    }

    private void feedDetector(Player player, long reactionMs, boolean perfect) {
        if (!acEnabled) {
            return;
        }
        Detector detector = detectors.computeIfAbsent(player.getUniqueId(), ignored -> new Detector());
        detector.add(reactionMs, perfect, acWindowSize);
        evaluate(player, detector);
    }

    private void evaluate(Player player, Detector detector) {
        int total = detector.samples.size();
        if (total < acMinSamples) {
            return;
        }

        int perfects = 0;
        int timed = 0;
        int instant = 0;
        double sum = 0.0D;
        for (long[] sample : detector.samples) {
            if (sample[1] == 1L) {
                perfects++;
            }
            if (sample[0] >= 0L) {
                timed++;
                sum += sample[0];
                if (sample[0] < acHumanFloorMs) {
                    instant++;
                }
            }
        }

        double successRate = perfects * 100.0D / total;
        double mean = timed > 0 ? sum / timed : 0.0D;
        double variance = 0.0D;
        if (timed > 1) {
            for (long[] sample : detector.samples) {
                if (sample[0] >= 0L) {
                    double diff = sample[0] - mean;
                    variance += diff * diff;
                }
            }
            variance /= timed;
        }
        double stddev = Math.sqrt(variance);
        double instantFraction = timed > 0 ? (double) instant / timed : 0.0D;

        boolean superhuman = successRate >= acMaxSuccessRate;
        boolean tooConsistent = timed >= 2 && stddev <= acMinReactionStddevMs;
        boolean tooFast = timed >= 2 && instantFraction >= acMaxInstantFraction;

        boolean flagged = acRequireBoth
                ? superhuman && (tooConsistent || tooFast)
                : superhuman || tooConsistent || tooFast;

        detector.flagged = flagged;
        if (!flagged) {
            return;
        }

        long now = System.currentTimeMillis();
        if (now - detector.lastAlertMs < acAlertCooldownMs) {
            return;
        }
        detector.lastAlertMs = now;

        StringBuilder reason = new StringBuilder();
        if (superhuman) {
            reason.append(String.format(java.util.Locale.US, "trafienia %.0f%%", successRate));
        }
        if (tooConsistent) {
            if (reason.length() > 0) {
                reason.append(", ");
            }
            reason.append(String.format(java.util.Locale.US, "rozrzut reakcji %.0fms", stddev));
        }
        if (tooFast) {
            if (reason.length() > 0) {
                reason.append(", ");
            }
            reason.append(String.format(java.util.Locale.US, "%.0f%% reakcji <%dms", instantFraction * 100.0D, acHumanFloorMs));
        }

        recordFlag(player.getUniqueId());
        writeAbuseLog(player, reason.toString(), successRate, stddev, total);
        fireAlert(player, reason.toString(), successRate, stddev);
    }

    private void writeAbuseLog(Player player, String reason, double successRate, double stddev, int samples) {
        if (!acLogToFile) {
            return;
        }
        String timestamp = java.time.LocalDateTime.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        String line = String.format(java.util.Locale.US,
                "[%s] %s (%s) - %s - trafienia %.1f%%, rozrzut %.0fms, prob %d%n",
                timestamp, player.getName(), player.getUniqueId(), reason, successRate, stddev, samples);
        runAsync(() -> {
            File logFile = new File(getDataFolder(), "naduzycia.log");
            try {
                if (!getDataFolder().exists()) {
                    getDataFolder().mkdirs();
                }
                java.nio.file.Files.writeString(logFile.toPath(), line,
                        java.nio.charset.StandardCharsets.UTF_8,
                        java.nio.file.StandardOpenOption.CREATE,
                        java.nio.file.StandardOpenOption.APPEND);
            } catch (IOException exception) {
                getLogger().warning("Nie mozna zapisac naduzycia.log: " + exception.getMessage());
            }
        });
    }

    void runAsync(Runnable runnable) {
        Tasks.async(this, runnable);
    }

    private void fireAlert(Player player, String reason, double successRate, double stddev) {
        String name = player.getName();
        getLogger().warning("Mozliwy automat na ryby: " + name + " (" + reason + ")");
        String message = color("&8[&bPerfectFishing&8] &e" + name
                + " &7moze uzywac automatu na ryby &8(" + reason + ")");
        runGlobal(() -> {
            if (acNotifyStaff) {
                for (Player online : Bukkit.getOnlinePlayers()) {
                    if (online.hasPermission("perfectfishing.alerts")) {
                        online.sendMessage(message);
                    }
                }
            }
            for (String command : acCommands) {
                if (command == null || command.isBlank()) {
                    continue;
                }
                String parsed = command
                        .replace("%player%", name)
                        .replace("%success_rate%", String.format(java.util.Locale.US, "%.1f", successRate))
                        .replace("%reaction_stddev%", String.format(java.util.Locale.US, "%.0f", stddev));
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), parsed);
            }
        });
    }

    void runGlobal(Runnable runnable) {
        Tasks.global(this, runnable);
    }

    private void recordFlag(UUID playerId) {
        PlayerStats playerStats = stats.computeIfAbsent(playerId, ignored -> new PlayerStats());
        playerStats.flags++;
        markStatsDirty();
    }

    private void resetExploitStreak(UUID playerId) {
        ExploitState state = exploitStates.get(playerId);
        if (state != null) {
            state.blockedStreak = 0;
        }
    }

    private void registerBlockedCatch(Player player) {
        if (!exEnabled) {
            return;
        }
        ExploitState state = exploitStates.computeIfAbsent(player.getUniqueId(), ignored -> new ExploitState());
        state.blockedStreak++;
        if (state.blockedStreak >= exSpamThreshold) {
            logExploit(player, "SPAM_CATCH",
                    state.blockedStreak + " zablokowanych zlowien z rzedu (spam po nietrafionej minigrze)");
        }
    }

    private void logExploit(Player player, String type, String detail) {
        if (!exEnabled) {
            return;
        }
        recordExploitAttempt(player.getUniqueId());
        if (exLogToFile) {
            writeExploitLog(player, type, detail);
        }
        fireExploitAlert(player, type, detail);
    }

    private void writeExploitLog(Player player, String type, String detail) {
        String timestamp = java.time.LocalDateTime.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        String line = String.format(java.util.Locale.US,
                "[%s] %s (%s) - %s - %s%n",
                timestamp, player.getName(), player.getUniqueId(), type, detail);
        runAsync(() -> {
            File logFile = new File(getDataFolder(), "exploity.log");
            try {
                if (!getDataFolder().exists()) {
                    getDataFolder().mkdirs();
                }
                java.nio.file.Files.writeString(logFile.toPath(), line,
                        java.nio.charset.StandardCharsets.UTF_8,
                        java.nio.file.StandardOpenOption.CREATE,
                        java.nio.file.StandardOpenOption.APPEND);
            } catch (IOException exception) {
                getLogger().warning("Nie mozna zapisac exploity.log: " + exception.getMessage());
            }
        });
    }

    private void fireExploitAlert(Player player, String type, String detail) {
        ExploitState state = exploitStates.computeIfAbsent(player.getUniqueId(), ignored -> new ExploitState());
        long now = System.currentTimeMillis();
        if (now - state.lastAlertMs < exAlertCooldownMs) {
            return;
        }
        state.lastAlertMs = now;

        String name = player.getName();
        getLogger().warning("Proba wykorzystania buga na ryby: " + name + " [" + type + "] " + detail);
        if (!exNotifyStaff) {
            return;
        }
        String message = color("&8[&bPerfectFishing&8] &e" + name
                + " &7probuje wykorzystac buga na ryby &8(" + type + ": " + detail + ")");
        runGlobal(() -> {
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (online.hasPermission("perfectfishing.alerts")) {
                    online.sendMessage(message);
                }
            }
        });
    }

    private void recordExploitAttempt(UUID playerId) {
        PlayerStats playerStats = stats.computeIfAbsent(playerId, ignored -> new PlayerStats());
        playerStats.exploitAttempts++;
        markStatsDirty();
    }

    /**
     * @return true if EvenMoreFish is installed AND the player has custom
     * fishing toggled off (/emf toggle). When EMF is absent this is always
     * false, so the minigame runs for everyone as before.
     */
    public boolean isEmfFishingDisabled(Player player) {
        NamespacedKey key = resolveEmfToggleKey();
        if (key == null) {
            return false;
        }
        return player.getPersistentDataContainer()
                .getOrDefault(key, PersistentDataType.BOOLEAN, false);
    }

    private NamespacedKey resolveEmfToggleKey() {
        if (emfLookedUp == null) {
            Plugin emf = Bukkit.getPluginManager().getPlugin("EvenMoreFish");
            if (emf != null) {
                // Mirrors EMF's own NamespacedKey(plugin, "fish-disabled").
                emfFishDisabledKey = new NamespacedKey(emf, "fish-disabled");
            }
            emfLookedUp = Boolean.TRUE;
        }
        return emfFishDisabledKey;
    }

    private void registerPlaceholders() {
        if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            getLogger().info("PlaceholderAPI not found. Placeholders disabled.");
            return;
        }
        new PerfectFishingExpansion().register();
        String lfId = getConfig().getString("placeholders-lfish", "lfish");
        if (lfId != null && !lfId.isBlank() && !lfId.equalsIgnoreCase("false")) {
            new LfishExpansion(lite, lfId, getDescription().getVersion()).register();
            getLogger().info("Placeholdery zgodne z LiteFish: %" + lfId + "_...%");
        }
        getLogger().info("PlaceholderAPI placeholders registered.");
    }

    private final class Challenge {
        private final UUID playerId;
        private final int targetStart;
        private final int targetWidth;
        private final long startMillis = System.currentTimeMillis();
        private int marker;
        private int direction = 1;
        private int ageTicks;
        private boolean armed;
        private TaskHandle task;

        private Challenge(UUID playerId, int targetStart, int targetWidth) {
            this.playerId = playerId;
            this.targetStart = targetStart;
            this.targetWidth = targetWidth;
        }

        private boolean isTarget(int position) {
            return position >= targetStart && position < targetStart + targetWidth;
        }

        private boolean isPerfect() {
            return isTarget(marker);
        }

        private void step() {
            ageTicks += updatePeriodTicks;
            marker += direction;
            if (marker >= barLength - 1) {
                marker = barLength - 1;
                direction = -1;
            } else if (marker <= 0) {
                marker = 0;
                direction = 1;
            }
        }

        private void cancelTask() {
            if (task != null) {
                task.cancel();
                task = null;
            }
        }
    }

    private interface TaskHandle {
        void cancel();
    }

    private static final class ExploitState {
        private int blockedStreak;
        private long lastAlertMs;
    }

    private static final class Detector {
        private final java.util.ArrayDeque<long[]> samples = new java.util.ArrayDeque<>();
        private long lastAlertMs;
        private boolean flagged;

        private void add(long reactionMs, boolean perfect, int window) {
            samples.addLast(new long[]{reactionMs, perfect ? 1L : 0L});
            while (samples.size() > window) {
                samples.removeFirst();
            }
        }
    }

    private static final class PlayerStats {
        private static final PlayerStats EMPTY = new PlayerStats();
        private int attempts;
        private int successes;
        private int fails;
        private int streak;
        private int bestStreak;
        private int flags;
        private int exploitAttempts;

        private int successRate() {
            if (attempts <= 0) {
                return 0;
            }
            return (int) Math.round((successes * 100.0D) / attempts);
        }
    }

    private final class PerfectFishingExpansion extends PlaceholderExpansion {

        @Override
        public String getIdentifier() {
            return "perfectfishing";
        }

        @Override
        public String getAuthor() {
            return "BFSCode";
        }

        @Override
        public String getVersion() {
            return PerfectFishingPlugin.this.getDescription().getVersion();
        }

        @Override
        public boolean persist() {
            return true;
        }

        @Override
        public String onRequest(OfflinePlayer player, String params) {
            if (player == null) {
                return "";
            }

            PlayerStats playerStats = getStats(player.getUniqueId());
            return switch (params.toLowerCase()) {
                case "successes", "perfects" -> String.valueOf(playerStats.successes);
                case "fails" -> String.valueOf(playerStats.fails);
                case "attempts" -> String.valueOf(playerStats.attempts);
                case "streak" -> String.valueOf(playerStats.streak);
                case "best_streak" -> String.valueOf(playerStats.bestStreak);
                case "success_rate" -> String.valueOf(playerStats.successRate());
                case "flags" -> String.valueOf(playerStats.flags);
                case "exploit_attempts" -> String.valueOf(playerStats.exploitAttempts);
                case "suspicious" -> {
                    Detector detector = detectors.get(player.getUniqueId());
                    yield String.valueOf(detector != null && detector.flagged);
                }
                case "level", "level_name", "level_exp", "level_need", "caught", "max_weight" ->
                        new LfishExpansion(lite, "perfectfishing", "").onRequest(player, params);
                case "etf_toggle", "emf_toggle" -> {
                    // true = EMF custom fishing ON (minigame runs for the player),
                    // false = toggled off. Empty for offline players (PDC read
                    // needs an online player).
                    if (player instanceof Player online) {
                        yield String.valueOf(!isEmfFishingDisabled(online));
                    }
                    yield "";
                }
                default -> "";
            };
        }
    }
}
