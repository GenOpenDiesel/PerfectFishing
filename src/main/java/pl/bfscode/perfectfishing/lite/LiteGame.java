package pl.bfscode.perfectfishing.lite;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.entity.FishHook;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Minigra w stylu LiteFish (typ "base"): w tytule linia kropek, po ktorej odbija sie
 * znacznik (hook). Gracz klika (zaciaga wedke), gdy znacznik stoi na celu.
 * Trafienie = +1 punkt i nowy cel, pudlo = -1 zycie. Pasek postepu w subtitle.
 */
public final class LiteGame {

    public enum Result { HIT, MISS, WIN, LOSE }

    public final UUID playerId;
    public final FishHook hook;
    public final EquipmentSlot hand;
    public final boolean lava;
    public final GameStyle style;
    /** Przedmiot z vanilla (woda) - EMF podmieni go przy syntetycznym CAUGHT_FISH. */
    public ItemStack vanillaItem;
    public int vanillaExp;
    /** Wylosowany lup z lawy. */
    public List<ItemStack> lavaLoot;
    public double lavaExp;
    public String lavaLootId;

    final int size;
    int target;
    int hookPos;
    boolean forward = true;
    int lives;
    final int targetScore;
    int score;
    int ticks;
    int ticksPerStep;
    long hookOnTargetSinceMs;
    public final long startMs = System.currentTimeMillis();
    public ScheduledTask task;
    public boolean finished;

    public LiteGame(UUID playerId, FishHook hook, EquipmentSlot hand, boolean lava, GameStyle style, int targetScore) {
        this.playerId = playerId;
        this.hook = hook;
        this.hand = hand;
        this.lava = lava;
        this.style = style;
        this.size = Math.max(2, style.size);
        this.lives = Math.max(1, style.lives);
        this.targetScore = Math.max(1, targetScore);
        this.ticksPerStep = Math.max(1, style.ticksPerStep);
        this.target = ThreadLocalRandom.current().nextInt(size);
        this.hookPos = 0;
        if (hookPos == target) {
            hookOnTargetSinceMs = System.currentTimeMillis();
        }
    }

    /** Wywolywane co tick. Zwraca true, jesli znacznik sie przesunal. */
    public boolean tick() {
        ticks++;
        if (ticks % ticksPerStep != 0) {
            return false;
        }
        if (forward) {
            hookPos++;
        } else {
            hookPos--;
        }
        if (hookPos >= size - 1 || hookPos <= 0) {
            forward = !forward;
        }
        hookPos = Math.max(0, Math.min(size - 1, hookPos));
        if (hookPos == target) {
            hookOnTargetSinceMs = System.currentTimeMillis();
        }
        return true;
    }

    /** Reakcja (ms) od wejscia znacznika na cel; -1 gdy klik poza celem. */
    public long reactionMs() {
        return hookPos == target ? System.currentTimeMillis() - hookOnTargetSinceMs : -1L;
    }

    public Result click() {
        if (hookPos == target) {
            score++;
            if (score >= targetScore) {
                return Result.WIN;
            }
            target = ThreadLocalRandom.current().nextInt(size);
            if (target == hookPos) {
                hookOnTargetSinceMs = System.currentTimeMillis();
            }
            return Result.HIT;
        }
        lives--;
        return lives <= 0 ? Result.LOSE : Result.MISS;
    }

    public int ticks() {
        return ticks;
    }

    /** Linia tytulu jak w LiteFish (MiniMessage). */
    public String renderTitle() {
        StringBuilder line = new StringBuilder();
        line.append(' ');
        for (int i = 0; i < size; i++) {
            if (i == hookPos) {
                line.append(hookPos == target && style.hookOnTarget != null ? style.hookOnTarget : style.hook);
            } else if (i == target) {
                line.append(style.target);
            } else {
                line.append(style.line);
            }
        }
        line.append("<white> ");
        String icon = style.lifeIcon == null ? "" : style.lifeIcon;
        for (int i = 0; i < lives; i++) {
            if (i % 2 == 0) {
                line.insert(0, icon);
            } else {
                line.append(icon);
            }
        }
        if (lives % 2 != 0) {
            line.append(icon.contains("❤") || icon.contains("\uD83C\uDFA3") ? "  " : " ");
        }
        return line.toString();
    }

    public String renderSubtitle() {
        StringBuilder sub = new StringBuilder();
        int filled = (int) Math.round((double) score / targetScore * 10.0D);
        for (int i = 0; i < 10; i++) {
            sub.append(i < filled ? style.progress : style.progressEmpty);
        }
        return sub.toString();
    }
}
