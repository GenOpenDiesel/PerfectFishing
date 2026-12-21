package pl.bfscode.perfectfishing.lite;

import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

/** /lfish i /fish jak w LiteFish: sell, catalog, top, poziom - kieruje do EvenMoreFish. */
public final class LfishCommand implements TabExecutor {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private final LiteFishing fishing;

    public LfishCommand(LiteFishing fishing) {
        this.fishing = fishing;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "sell", "sprzedaj", "shop", "sklep" -> {
                if (sender instanceof Player p) {
                    p.performCommand("emf shop");
                }
            }
            case "sellall" -> {
                if (sender instanceof Player p) {
                    p.performCommand("emf sellall");
                }
            }
            case "catalog", "katalog", "journal" -> {
                if (sender instanceof Player p) {
                    p.performCommand("emf journal");
                }
            }
            case "top", "topka" -> showTop(sender);
            case "level", "poziom", "stats", "statystyki" -> showLevel(sender, args.length > 1 ? args[1] : null);
            default -> {
                sender.sendMessage(MM.deserialize("<#FF8C26>[Ryby] <gray>/" + label + " sell <dark_gray>- <white>sprzedaż ryb"));
                sender.sendMessage(MM.deserialize("<#FF8C26>[Ryby] <gray>/" + label + " catalog <dark_gray>- <white>katalog ryb"));
                sender.sendMessage(MM.deserialize("<#FF8C26>[Ryby] <gray>/" + label + " top <dark_gray>- <white>najcięższe ryby"));
                sender.sendMessage(MM.deserialize("<#FF8C26>[Ryby] <gray>/" + label + " poziom <dark_gray>- <white>twój poziom wędkarza"));
            }
        }
        return true;
    }

    private void showTop(CommandSender sender) {
        List<AnglerData.TopEntry> top = fishing.data().weightTop();
        sender.sendMessage(MM.deserialize("<#FF8C26>[Ryby] <white>Najcięższe ryby:"));
        for (int i = 0; i < Math.min(10, top.size()); i++) {
            AnglerData.TopEntry e = top.get(i);
            OfflinePlayer op = Bukkit.getOfflinePlayer(e.owner);
            sender.sendMessage("§7" + (i + 1) + ". §f" + (op.getName() == null ? e.owner : op.getName()) + " §8• §r"
                    + fishing.data().fishName(e.fishKey) + " §8- §b" + LiteFishing.fmt(e.value) + " kg");
        }
    }

    private void showLevel(CommandSender sender, String name) {
        OfflinePlayer target;
        if (name != null && sender.hasPermission("perfectfishing.admin")) {
            target = Bukkit.getOfflinePlayerIfCached(name);
        } else if (sender instanceof Player p) {
            target = p;
        } else {
            sender.sendMessage("/lfish poziom <gracz>");
            return;
        }
        if (target == null) {
            sender.sendMessage("§cNie znaleziono gracza.");
            return;
        }
        AnglerData.Profile prof = fishing.data().get(target.getUniqueId());
        AnglerData.Levels levels = fishing.levels();
        double exp = prof == null ? 0 : prof.expTotal;
        int level = levels.levelOf(exp);
        sender.sendMessage(MM.deserialize("<#FF8C26>[Ryby] <white>" + target.getName() + "<gray>: ")
                .append(MM.deserialize(levels.name(level)))
                .append(MM.deserialize(" <gray>(" + LiteFishing.fmt(levels.expInLevel(exp)) + "/"
                        + LiteFishing.fmt(levels.needForNext(level)) + " exp), złowione: <white>"
                        + (prof == null ? 0 : prof.caught))));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return List.of("sell", "sellall", "catalog", "top", "poziom");
        }
        return List.of();
    }
}
