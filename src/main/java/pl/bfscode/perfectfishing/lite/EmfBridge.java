package pl.bfscode.perfectfishing.lite;

import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Most do EvenMoreFish bez zaleznosci w buildzie (refleksja na publicznym API:
 * com.oheers.fish.api.fishing.items.AbstractFishManager / IFish).
 */
public final class EmfBridge {

    private final Logger log;
    private boolean resolved;
    private Method getInstance;
    private Method getFish;
    private Method createCopy;
    private Method setLength;
    private Method setFisherman;
    private Method give;
    private Method getFishByItem;
    private Method getId;
    private Method getRarity;
    private Method rarityGetId;
    private Method getLength;

    public EmfBridge(Logger log) {
        this.log = log;
    }

    public boolean isAvailable() {
        Plugin p = Bukkit.getPluginManager().getPlugin("EvenMoreFish");
        if (p == null || !p.isEnabled()) {
            return false;
        }
        return resolve();
    }

    private synchronized boolean resolve() {
        if (resolved) {
            return getInstance != null;
        }
        resolved = true;
        try {
            Plugin p = Bukkit.getPluginManager().getPlugin("EvenMoreFish");
            ClassLoader cl = p.getClass().getClassLoader();
            Class<?> mgr = Class.forName("com.oheers.fish.api.fishing.items.AbstractFishManager", true, cl);
            Class<?> fish = Class.forName("com.oheers.fish.api.fishing.items.IFish", true, cl);
            getInstance = mgr.getMethod("getInstance");
            getFish = mgr.getMethod("getFish", String.class, String.class);
            createCopy = fish.getMethod("createCopy");
            setLength = fish.getMethod("setLength", Float.class);
            setFisherman = fish.getMethod("setFisherman", UUID.class);
            give = fish.getMethod("give");
            getFishByItem = mgr.getMethod("getFish", ItemStack.class);
            getId = fish.getMethod("getId");
            getRarity = fish.getMethod("getRarity");
            getLength = fish.getMethod("getLength");
            Class<?> rarity = Class.forName("com.oheers.fish.api.fishing.items.IRarity", true, cl);
            rarityGetId = rarity.getMethod("getId");
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            log.warning("Nie udalo sie podpiac EvenMoreFish API: " + e);
            getInstance = null;
            return false;
        }
    }

    /** Tworzy przedmiot ryby EMF; null gdy ryby nie ma w konfiguracji EMF. */
    public ItemStack createFish(String rarity, String fishId, Float length, UUID fisherman) {
        if (!isAvailable()) {
            return null;
        }
        try {
            Object manager = getInstance.invoke(null);
            Object fish = getFish.invoke(manager, rarity, fishId);
            if (fish == null) {
                return null;
            }
            Object copy = createCopy.invoke(fish);
            setLength.invoke(copy, length);
            setFisherman.invoke(copy, fisherman);
            return (ItemStack) give.invoke(copy);
        } catch (ReflectiveOperationException | RuntimeException e) {
            log.warning("EMF: nie mozna utworzyc ryby " + rarity + "/" + fishId + ": " + e);
            return null;
        }
    }

    /** Informacja o rybie EMF w przedmiocie. */
    public record FishInfo(String key, double length) {
    }

    /** Ryba EMF z przedmiotu albo null (EMF trzyma dane w custom_data, czytamy przez jego API). */
    public FishInfo fishInfo(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta() || !isAvailable()) {
            return null;
        }
        try {
            Object manager = getInstance.invoke(null);
            Object fish = getFishByItem.invoke(manager, item);
            if (fish == null) {
                return null;
            }
            String id = (String) getId.invoke(fish);
            Object rarity = getRarity.invoke(fish);
            String rid = (String) rarityGetId.invoke(rarity);
            float len = (Float) getLength.invoke(fish);
            return new FishInfo(rid + "/" + id, Math.max(0, len));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }
}
