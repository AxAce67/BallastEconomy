package sh.aki.ballast.paper;

import java.sql.SQLException;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Opens each player's account while they connect (off the main thread), so it is ready when they arrive. */
final class JoinListener implements Listener {

    private final Accounts accounts;
    private final Logger log;

    JoinListener(Accounts accounts, Logger log) {
        this.accounts = accounts;
        this.log = log;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    void onConnect(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            return;
        }
        try {
            accounts.join(event.getUniqueId(), event.getName());
        } catch (SQLException e) {
            log.log(Level.SEVERE, "Could not open the account of " + event.getName(), e);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    void onQuit(PlayerQuitEvent event) {
        accounts.quit(event.getPlayer().getUniqueId());
    }
}
