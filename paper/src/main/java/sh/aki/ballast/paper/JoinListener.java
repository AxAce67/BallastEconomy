package sh.aki.ballast.paper;

import java.sql.SQLException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * Opens each player's account while they connect (off the main thread), so it is ready when they arrive.
 *
 * <p>Someone who connects again while still here is let in before their old connection quits, and that quit forgets
 * what was loaded. Then, or when loading failed, it is loaded again once they have arrived.
 */
final class JoinListener implements Listener {

    private final BallastPlugin plugin;
    private final Accounts accounts;
    /** null when jobs are off; quests and the market likewise */
    private final JobService jobs;
    private final Quests quests;
    private final Market market;
    /** Players between their join and their quit. */
    private final Set<UUID> here = ConcurrentHashMap.newKeySet();

    JoinListener(BallastPlugin plugin) {
        this.plugin = plugin;
        this.accounts = plugin.accounts();
        this.jobs = plugin.jobs();
        this.quests = plugin.quests();
        this.market = plugin.market();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    void onConnect(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            return;
        }
        try {
            // In turn, so what they earned before they left a moment ago is saved first.
            accounts.inTurn(() -> open(event.getUniqueId(), event.getName()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Could not open the account of " + event.getName(), e);
        }
    }

    /** Worker thread. What is in memory for a player who is here is newer than the database and stays. */
    private void open(UUID id, String name) throws SQLException {
        boolean fresh = !here.contains(id);
        if (fresh || accounts.cached(id).isEmpty()) {
            accounts.join(id, name);
        }
        if (jobs != null && (fresh || !jobs.loaded(id))) {
            jobs.load(id);
        }
        if (quests != null && (fresh || !quests.loaded(id))) {
            quests.load(id, quests.activeJobs(id));
        }
    }

    /** The player is here now. Main thread. */
    void arrived(Player p) {
        UUID id = p.getUniqueId();
        here.add(id);
        if (accounts.cached(id).isEmpty() || jobs != null && !jobs.loaded(id)) {
            accounts.async(() -> open(id, p.getName()), () -> { });
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    void onArrive(PlayerJoinEvent event) {
        arrived(event.getPlayer());
        plugin.deliveries().resume(event.getPlayer(), true);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    void onJoin(PlayerJoinEvent event) {
        if (market != null) {
            market.remind(event.getPlayer());
        }
        if (quests != null) {
            Player p = event.getPlayer();
            Bukkit.getScheduler().runTaskLater(plugin, () -> quests.greet(p), 60);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        here.remove(id);
        if (jobs != null) {
            jobs.unload(id);
        }
        if (quests != null) {
            quests.forget(id);
        }
        accounts.quit(id);
    }
}
