package sh.aki.ballast.paper;

import java.sql.SQLException;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** Opens each player's account while they connect (off the main thread), so it is ready when they arrive. */
final class JoinListener implements Listener {

    private final Accounts accounts;
    private final JobService jobs;
    private final Market market;
    private final Logger log;

    /** @param jobs null when jobs are off; market likewise */
    private final Quests quests;

    JoinListener(Accounts accounts, JobService jobs, Quests quests, Market market, Logger log) {
        this.quests = quests;
        this.accounts = accounts;
        this.jobs = jobs;
        this.market = market;
        this.log = log;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    void onConnect(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            return;
        }
        try {
            accounts.join(event.getUniqueId(), event.getName());
            if (jobs != null) {
                jobs.load(event.getUniqueId());
                if (quests != null) {
                    quests.load(event.getUniqueId(), quests.activeJobs(event.getUniqueId()));
                }
            }
        } catch (SQLException e) {
            log.log(Level.SEVERE, "Could not open the account of " + event.getName(), e);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    void onJoin(PlayerJoinEvent event) {
        if (market != null) {
            market.remind(event.getPlayer());
        }
        if (quests != null) {
            Player p = event.getPlayer();
            Bukkit.getScheduler().runTaskLater(JavaPlugin.getPlugin(BallastPlugin.class),
                    () -> quests.greet(p), 60);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    void onQuit(PlayerQuitEvent event) {
        if (jobs != null) {
            jobs.unload(event.getPlayer().getUniqueId());
        }
        if (quests != null) {
            quests.forget(event.getPlayer().getUniqueId());
        }
        accounts.quit(event.getPlayer().getUniqueId());
    }
}
