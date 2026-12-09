package sh.aki.ballast.paper;

import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.Reason;
import sh.aki.ballast.core.Result;
import sh.aki.ballast.core.Status;

/** Takes a share of a player's money when they die. The money is destroyed, so it also takes money out. */
final class DeathListener implements Listener {

    record Settings(double share, long max) {
        static Settings of(FileConfiguration c) {
            return new Settings(Math.max(0, Math.min(1, c.getDouble("death.lose", 0))),
                    Math.max(0, c.getLong("death.max", 0)));
        }

        /** What dying costs with this balance. */
        long loss(long balance) {
            long x = (long) Math.floor(balance * share);
            return max > 0 ? Math.min(max, x) : x;
        }
    }

    private final BallastPlugin plugin;
    private volatile Settings settings;

    DeathListener(BallastPlugin plugin, Settings settings) {
        this.plugin = plugin;
        this.settings = settings;
    }

    void settings(Settings s) {
        this.settings = s;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        Settings settings = this.settings;
        if (settings.share() <= 0 || p.hasPermission("ballast.death.keep")) {
            return;
        }
        UUID id = p.getUniqueId();
        Accounts a = plugin.accounts();
        a.async(() -> {
            long loss = settings.loss(a.balance(id).orElse(Money.ZERO).amount());
            if (loss <= 0) {
                return;
            }
            Result r = a.store().withdraw(id, Money.of(loss), Reason.DEATH, "death");
            if (r.status() == Status.OK) {
                a.refresh(id);
                plugin.messages().send(p, "death.lost", Placeholder.unparsed("amount", a.format(Money.of(loss))));
            }
        }, () -> { });
    }
}
