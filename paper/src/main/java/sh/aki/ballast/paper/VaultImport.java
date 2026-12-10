package sh.aki.ballast.paper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.scheduler.BukkitRunnable;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.Reason;

/**
 * Copies balances from another economy plugin through Vault, for servers moving to this one. The other plugin is
 * read on the main thread, a few players per tick, since many such plugins are not thread safe; the balances are
 * then written in the background. Only used when Vault is installed.
 */
final class VaultImport {

    private static final int PER_TICK = 100;

    private record Found(UUID id, String name, long balance) {
    }

    private final BallastPlugin plugin;

    VaultImport(BallastPlugin plugin) {
        this.plugin = plugin;
    }

    /** Economy plugins other than this one that Vault knows about. */
    List<String> sources() {
        List<String> out = new ArrayList<>();
        for (RegisteredServiceProvider<Economy> r : Bukkit.getServicesManager().getRegistrations(Economy.class)) {
            if (r.getPlugin() != plugin) {
                out.add(name(r));
            }
        }
        return out;
    }

    /** The economy's own name, which can differ from its plugin's. Spaces would not fit in a command. */
    private static String name(RegisteredServiceProvider<Economy> r) {
        String n = r.getProvider().getName();
        return n == null || n.isBlank() ? r.getPlugin().getName() : n.replace(' ', '_');
    }

    /**
     * Without {@code confirmed}, only says what would happen. Balances are read a few players a tick: many
     * economies read each one from their own database on the main thread, and a server can have thousands.
     */
    void run(CommandSender sender, String source, boolean confirmed) {
        Messages m = plugin.messages();
        Economy from = null;
        for (RegisteredServiceProvider<Economy> r : Bukkit.getServicesManager().getRegistrations(Economy.class)) {
            if (r.getPlugin() != plugin && (r.getPlugin().getName().equalsIgnoreCase(source)
                    || name(r).equalsIgnoreCase(source))) {
                from = r.getProvider();
            }
        }
        if (from == null) {
            List<String> sources = sources();
            m.send(sender, sources.isEmpty() ? "import.none" : "import.sources",
                    Placeholder.unparsed("plugins", String.join(", ", sources)));
            return;
        }
        OfflinePlayer[] players = Bukkit.getOfflinePlayers();
        if (!confirmed) {
            m.send(sender, "import.confirm", Placeholder.unparsed("plugin", source),
                    Placeholder.unparsed("count", Integer.toString(players.length)),
                    Placeholder.unparsed("command", "/ballast import " + source.toLowerCase(Locale.ROOT) + " confirm"));
            return;
        }
        m.send(sender, "import.started", Placeholder.unparsed("plugin", source));
        Economy economy = from;
        List<Found> found = new ArrayList<>();
        new BukkitRunnable() {
            private int next;

            @Override
            public void run() {
                for (int end = Math.min(players.length, next + PER_TICK); next < end; next++) {
                    OfflinePlayer p = players[next];
                    try {
                        if (economy.hasAccount(p)) {
                            double b = economy.getBalance(p);
                            String name = p.getName() != null ? p.getName() : p.getUniqueId().toString();
                            found.add(new Found(p.getUniqueId(), name, Double.isFinite(b)
                                    ? Math.max(0, (long) Math.floor(b)) : 0));
                        }
                    } catch (RuntimeException e) {
                        plugin.getLogger().warning("Could not read the balance of " + p.getUniqueId() + " from "
                                + source + ": " + e);
                    }
                }
                if (next >= players.length) {
                    cancel();
                    write(sender, source, found);
                }
            }
        }.runTaskTimer(plugin, 1, 1);
    }

    private void write(CommandSender sender, String source, List<Found> found) {
        Accounts a = plugin.accounts();
        a.async(() -> {
            long total = 0;
            for (Found f : found) {
                a.store().open(f.id(), f.name(), Money.ZERO);
                a.store().set(f.id(), Money.of(f.balance()), Reason.ADMIN, "import:" + source);
                a.refresh(f.id());
                total += f.balance();
            }
            plugin.messages().send(sender, "import.done", Placeholder.unparsed("count",
                    Integer.toString(found.size())), Placeholder.unparsed("total", a.format(Money.of(total))),
                    Placeholder.unparsed("plugin", source));
        }, () -> plugin.messages().send(sender, "error"));
    }
}
