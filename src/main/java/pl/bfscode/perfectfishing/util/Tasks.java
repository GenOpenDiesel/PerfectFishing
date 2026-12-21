package pl.bfscode.perfectfishing.util;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Schedulery zgodne z Paper i Folia (API regionow jest w paper-api od 1.20).
 * Delay/period w tickach musza byc >= 1.
 */
public final class Tasks {

    private Tasks() {
    }

    /** Zadanie na watku encji (gracz, spławik). Zwraca null, jesli encja juz nie istnieje. */
    public static ScheduledTask entity(Plugin plugin, Entity entity, Runnable task) {
        return entity.getScheduler().run(plugin, t -> task.run(), null);
    }

    public static ScheduledTask entityLater(Plugin plugin, Entity entity, Runnable task, long delayTicks) {
        return entity.getScheduler().runDelayed(plugin, t -> task.run(), null, Math.max(1L, delayTicks));
    }

    public static ScheduledTask entityTimer(Plugin plugin, Entity entity, Consumer<ScheduledTask> task,
                                            Runnable retired, long delayTicks, long periodTicks) {
        return entity.getScheduler().runAtFixedRate(plugin, task, retired,
                Math.max(1L, delayTicks), Math.max(1L, periodTicks));
    }

    public static ScheduledTask region(Plugin plugin, Location location, Runnable task) {
        return Bukkit.getRegionScheduler().run(plugin, location, t -> task.run());
    }

    public static ScheduledTask global(Plugin plugin, Runnable task) {
        return Bukkit.getGlobalRegionScheduler().run(plugin, t -> task.run());
    }

    public static ScheduledTask globalTimer(Plugin plugin, Runnable task, long delayTicks, long periodTicks) {
        return Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, t -> task.run(),
                Math.max(1L, delayTicks), Math.max(1L, periodTicks));
    }

    public static ScheduledTask async(Plugin plugin, Runnable task) {
        return Bukkit.getAsyncScheduler().runNow(plugin, t -> task.run());
    }

    public static ScheduledTask asyncTimer(Plugin plugin, Runnable task, long delaySeconds, long periodSeconds) {
        return Bukkit.getAsyncScheduler().runAtFixedRate(plugin, t -> task.run(),
                Math.max(1L, delaySeconds), Math.max(1L, periodSeconds), TimeUnit.SECONDS);
    }

    public static void cancel(ScheduledTask task) {
        if (task != null && !task.isCancelled()) {
            task.cancel();
        }
    }
}
