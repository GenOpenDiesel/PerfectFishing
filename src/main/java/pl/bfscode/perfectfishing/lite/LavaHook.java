package pl.bfscode.perfectfishing.lite;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.FishHook;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;
import pl.bfscode.perfectfishing.util.Tasks;

import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/**
 * Spławik w lawie (jak BobberManager z LiteFish): unosi sie na powierzchni lawy,
 * po losowym czasie podplywa "ryba" (czastki lawy) i jest branie przez bite-ticks.
 * Tick idzie na schedulerze spławika (Folia: region spławika).
 */
public final class LavaHook {

    public enum State { FALLING, WAITING, APPROACH, BITE, GAME, DONE }

    private final Plugin plugin;
    private final Map<java.util.UUID, LavaHook> registry;
    public final FishHook hook;
    public final java.util.UUID playerId;
    private final Range waitSeconds;
    private final int biteTicks;
    private final int fallTimeoutTicks;
    private final Consumer<LavaHook> onBite;

    private volatile State state = State.FALLING;
    private int timer;
    private int fallTicks;
    private int dip;
    private double surfaceY;
    private Location fishLoc;
    private Vector direction;
    private ScheduledTask task;

    public LavaHook(Plugin plugin, Map<java.util.UUID, LavaHook> registry, FishHook hook, java.util.UUID playerId,
                    Range waitSeconds, int biteTicks, Consumer<LavaHook> onBite) {
        this.plugin = plugin;
        this.registry = registry;
        this.hook = hook;
        this.playerId = playerId;
        this.waitSeconds = waitSeconds;
        this.biteTicks = Math.max(10, biteTicks);
        this.fallTimeoutTicks = 100;
        this.onBite = onBite;
    }

    public void start() {
        registry.put(hook.getUniqueId(), this);
        task = Tasks.entityTimer(plugin, hook, t -> tick(), this::retire, 1L, 1L);
        if (task == null) {
            retire();
        }
    }

    public State state() {
        return state;
    }

    public boolean isInLava() {
        State s = state;
        return s != State.FALLING && s != State.DONE;
    }

    public boolean isBiting() {
        return state == State.BITE;
    }

    /** Minigra trwa - spławik dalej unosi sie, ale nie ma nowych bran. */
    public void enterGame() {
        state = State.GAME;
    }

    public void stop() {
        state = State.DONE;
        Tasks.cancel(task);
        registry.remove(hook.getUniqueId());
    }

    private void retire() {
        state = State.DONE;
        registry.remove(hook.getUniqueId());
    }

    private void tick() {
        if (state == State.DONE || !hook.isValid()) {
            stop();
            return;
        }
        Block block = hook.getLocation().getBlock();
        if (state == State.FALLING) {
            if (block.getType() == Material.LAVA) {
                Block top = block;
                for (int i = 0; i < 6 && top.getRelative(BlockFace.UP).getType() == Material.LAVA; i++) {
                    top = top.getRelative(BlockFace.UP);
                }
                surfaceY = top.getY() + 0.75D;
                hook.setGravity(false);
                hook.setInvulnerable(true);
                hook.setFireTicks(0);
                hook.setVisualFire(false);
                hook.getWorld().playSound(hook.getLocation(), Sound.BLOCK_LAVA_POP, 1.0F, 1.0F);
                newWait();
                return;
            }
            if (block.getType() == Material.WATER || hook.isOnGround() || ++fallTicks > fallTimeoutTicks) {
                stop();
            }
            return;
        }

        keepAfloat();

        switch (state) {
            case WAITING -> {
                if (--timer <= 0) {
                    startApproach();
                }
            }
            case APPROACH -> approach();
            case BITE -> {
                if (--timer <= 0) {
                    newWait();
                }
            }
            default -> {
            }
        }
    }

    private void keepAfloat() {
        hook.setFireTicks(0);
        double y = hook.getLocation().getY();
        double target = surfaceY - (dip > 0 ? 0.25D : 0.0D);
        if (dip > 0) {
            dip--;
        }
        double vy = Math.max(-0.2D, Math.min(0.2D, (target - y) * 0.3D));
        hook.setVelocity(new Vector(0, vy, 0));
    }

    private void newWait() {
        state = State.WAITING;
        timer = (int) Math.max(1, Math.round(waitSeconds.random() * 20.0D));
    }

    private void startApproach() {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Location base = hook.getLocation().getBlock().getLocation();
        Location loc = base.clone().add(r.nextInt(-4, 5) + 0.5D, 0, r.nextInt(-4, 5) + 0.5D);
        loc.setY(surfaceY + 0.1D);
        if (!Bukkit.isOwnedByCurrentRegion(loc) || loc.clone().add(0, -0.5D, 0).getBlock().getType() != Material.LAVA) {
            newWait();
            return;
        }
        Vector d = hook.getLocation().toVector().subtract(loc.toVector()).setY(0);
        if (d.lengthSquared() < 0.25D) {
            bite();
            return;
        }
        fishLoc = loc;
        direction = d.normalize();
        state = State.APPROACH;
    }

    private void approach() {
        fishLoc.add(direction.clone().multiply(0.1D));
        if (!Bukkit.isOwnedByCurrentRegion(fishLoc) || fishLoc.clone().add(0, -0.5D, 0).getBlock().getType() != Material.LAVA) {
            hook.getWorld().playSound(hook.getLocation(), Sound.BLOCK_FIRE_EXTINGUISH, 0.6F, 1.0F);
            newWait();
            return;
        }
        hook.getWorld().spawnParticle(Particle.LAVA, fishLoc, 1, 0.1D, 0.1D, 0.1D, 0.001D);
        Location h = hook.getLocation();
        double dx = h.getX() - fishLoc.getX();
        double dz = h.getZ() - fishLoc.getZ();
        if (dx * dx + dz * dz < 0.25D) {
            bite();
        }
    }

    private void bite() {
        state = State.BITE;
        timer = biteTicks;
        dip = 8;
        hook.getWorld().playSound(hook.getLocation(), Sound.BLOCK_FIRE_EXTINGUISH, 1.0F, 1.0F);
        hook.getWorld().spawnParticle(Particle.LAVA, hook.getLocation(), 20, 0.1D, 0.1D, 0.1D, 0.001D);
        onBite.accept(this);
    }
}
