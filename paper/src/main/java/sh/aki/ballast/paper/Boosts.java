package sh.aki.ballast.paper;

import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import sh.aki.ballast.core.jobs.Boost;
import sh.aki.ballast.core.jobs.BoostStore;

/** Pay events. Every server reads them from the database and tells its players when one starts or ends. */
final class Boosts {

    private final BallastPlugin plugin;
    private final BoostStore store;
    private volatile List<Boost> current = List.of();
    private final Set<Long> on = new HashSet<>();
    private boolean loaded;

    Boosts(BallastPlugin plugin, BoostStore store) {
        this.plugin = plugin;
        this.store = store;
    }

    BoostStore store() {
        return store;
    }

    List<Boost> current() {
        return current;
    }

    /** What pay in a job is multiplied by now. Any thread. */
    double multiplier(String job) {
        return BoostStore.multiplier(current, job, System.currentTimeMillis());
    }

    /** Reads boosts again and announces the ones that started or ended. Worker thread. */
    synchronized void reload() throws SQLException {
        long now = System.currentTimeMillis();
        List<Boost> fresh = store.current(now);
        current = List.copyOf(fresh);
        Set<Long> nowOn = new HashSet<>();
        for (Boost b : fresh) {
            if (b.active(now)) {
                nowOn.add(b.id());
                // At start-up, only boosts that began just now are news.
                if (!on.contains(b.id()) && (loaded || now - b.starts() < 60_000)) {
                    announce(b, true);
                }
            }
        }
        if (loaded) {
            for (Long id : on) {
                if (!nowOn.contains(id)) {
                    announce(null, false);
                    break;
                }
            }
        }
        on.clear();
        on.addAll(nowOn);
        loaded = true;
    }

    private void announce(Boost b, boolean started) {
        Messages m = plugin.messages();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!started) {
                m.send(p, "boost.ended");
                continue;
            }
            m.send(p, "boost.started", Placeholder.unparsed("what", what(p, b)),
                    Placeholder.unparsed("times", times(b.multiplier())),
                    Placeholder.unparsed("minutes", Long.toString(Math.max(1, (b.ends() - System.currentTimeMillis()
                            + 59_999) / 60_000))),
                    Placeholder.unparsed("note", b.note()));
        }
    }

    String what(CommandSender to, Boost b) {
        Messages m = plugin.messages();
        if (b.job() == null) {
            return m.raw(m.language(to), "boost.all-jobs");
        }
        JobService jobs = plugin.jobs();
        return jobs == null ? b.job() : jobs.job(b.job()).map(j -> j.name(m.language(to))).orElse(b.job());
    }

    static String times(double x) {
        return String.format(Locale.ROOT, x == Math.rint(x) ? "×%.0f" : "×%.2f", x);
    }
}
