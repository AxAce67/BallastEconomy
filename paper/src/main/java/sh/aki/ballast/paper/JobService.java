package sh.aki.ballast.paper;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.logging.Level;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import sh.aki.ballast.core.jobs.ActionType;
import sh.aki.ballast.core.jobs.Job;
import sh.aki.ballast.core.jobs.JobStore;
import sh.aki.ballast.core.jobs.Membership;
import sh.aki.ballast.core.jobs.Payout;
import sh.aki.ballast.core.jobs.Payroll;
import sh.aki.ballast.core.jobs.Reward;
import sh.aki.ballast.core.tuning.Tuner;

/**
 * Jobs for the players on this server. Earnings are collected in memory on the main thread and paid in batches
 * (every few seconds, and when a player leaves), each batch one database transaction.
 */
final class JobService {

    enum JoinResult { JOINED, ALREADY, FULL, LOADING }

    private final BallastPlugin plugin;
    private final JobStore store;
    private final Payroll payroll = new Payroll();
    private final Map<UUID, Map<String, Membership>> members = new ConcurrentHashMap<>();
    /** Payouts the database did not take; tried again with the next ones. */
    private final Queue<Payout> unpaid = new ConcurrentLinkedQueue<>();
    private final JobFeedback feedback;
    private volatile JobsConfig config;
    private volatile int maxJobs;
    private volatile long hourly;

    JobService(BallastPlugin plugin, JobStore store, JobsConfig config, int maxJobs, long hourly) {
        this.plugin = plugin;
        this.store = store;
        this.feedback = new JobFeedback(plugin, this);
        configure(config, maxJobs, hourly);
    }

    void configure(JobsConfig config, int maxJobs, long hourly) {
        this.config = config;
        this.maxJobs = Math.max(1, maxJobs);
        this.hourly = Math.max(0, hourly);
    }

    JobStore store() {
        return store;
    }

    JobFeedback feedback() {
        return feedback;
    }

    Collection<Job> jobs() {
        return config.jobs().values();
    }

    Optional<Job> job(String id) {
        return Optional.ofNullable(config.jobs().get(id));
    }

    JobsConfig config() {
        return config;
    }

    int maxJobs() {
        return maxJobs;
    }

    long hourly() {
        return hourly;
    }

    /** Money per point in this job at this level. */
    double rate(Job job, int level) {
        Tuning t = plugin.tuning();
        double tuned = t == null ? 1.0 : t.value(Tuner.jobKey(job.id()));
        Boosts b = plugin.boosts();
        double boosted = b == null ? 1.0 : b.multiplier(job.id());
        return hourly / job.pointsPerHour() * config.leveling().bonus(level) * tuned * boosted;
    }

    /** Loads a joining player's jobs. Blocks; called while they connect. */
    void load(UUID player) throws SQLException {
        members.put(player, new LinkedHashMap<>(store.load(player)));
    }

    boolean loaded(UUID player) {
        return members.containsKey(player);
    }

    /** A player left: pays what they earned and forgets them. Main thread. */
    void unload(UUID player) {
        List<Payout> payouts = payroll.drain(player, this::membership);
        members.remove(player);
        feedback.forget(player);
        pay(payouts);
    }

    Map<String, Membership> of(UUID player) {
        return members.getOrDefault(player, Map.of());
    }

    long activeCount(UUID player) {
        return of(player).values().stream().filter(Membership::active).count();
    }

    /** Records an action. Main thread. */
    void earn(Player player, ActionType type, String target, double count) {
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        Map<String, Membership> mine = members.get(player.getUniqueId());
        if (mine == null) {
            return;
        }
        JobsConfig c = config;
        long now = System.currentTimeMillis();
        for (Membership m : mine.values()) {
            if (!m.active()) {
                continue;
            }
            Job job = c.jobs().get(m.job());
            if (job == null) {
                continue;
            }
            Optional<Reward> reward = job.reward(type, target);
            if (reward.isEmpty()) {
                continue;
            }
            Payroll.Earned e = payroll.add(player.getUniqueId(), job, reward.get(), count, rate(job, m.level()), now);
            int gained = m.addXp(e.xp(), c.leveling());
            feedback.earned(player, job, m, e.money());
            Quests q = plugin.quests();
            if (q != null) {
                q.counted(player, job, type, target, count);
            }
            if (gained > 0) {
                feedback.levelUp(player, job, m.level());
            }
        }
    }

    JoinResult join(Player player, Job job) {
        UUID id = player.getUniqueId();
        Map<String, Membership> mine = members.get(id);
        if (mine == null) {
            // Joining now would save level 1 over the level they have.
            plugin.accounts().async(() -> {
                if (!loaded(id)) {
                    load(id);
                }
            }, () -> { });
            return JoinResult.LOADING;
        }
        Membership m = mine.get(job.id());
        if (m != null && m.active()) {
            return JoinResult.ALREADY;
        }
        if (activeCount(player.getUniqueId()) >= maxJobs) {
            return JoinResult.FULL;
        }
        if (m == null) {
            m = new Membership(job.id(), 1, 0, true);
            mine.put(job.id(), m);
        } else {
            m.active(true);
        }
        save(player.getUniqueId(), m);
        Quests q = plugin.quests();
        if (q != null) {
            q.refresh(player);
        }
        return JoinResult.JOINED;
    }

    boolean leave(Player player, Job job) {
        Membership m = of(player.getUniqueId()).get(job.id());
        if (m == null || !m.active()) {
            return false;
        }
        m.active(false);
        save(player.getUniqueId(), m);
        return true;
    }

    /** Pays everyone's earnings so far. Main thread. */
    void flush() {
        pay(payroll.drain(null, this::membership));
    }

    /** Pays everything now, waiting for it. For shutdown. */
    void flushNow() {
        List<Payout> payouts = new ArrayList<>(unpaid);
        unpaid.clear();
        payouts.addAll(payroll.drain(null, this::membership));
        try {
            store.pay(payouts);
        } catch (SQLException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not pay job earnings on shutdown", e);
        }
    }

    private void pay(List<Payout> payouts) {
        if (payouts.isEmpty() && unpaid.isEmpty()) {
            return;
        }
        Accounts accounts = plugin.accounts();
        accounts.async(() -> {
            List<Payout> all = new ArrayList<>();
            for (Payout p = unpaid.poll(); p != null; p = unpaid.poll()) {
                all.add(p);
            }
            all.addAll(payouts);
            try {
                store.pay(all);
            } catch (SQLException e) {
                unpaid.addAll(all);
                throw e;
            }
            for (Payout p : all) {
                if (p.money().amount() > 0) {
                    accounts.refresh(p.player());
                }
            }
        }, () -> { });
    }

    private void save(UUID player, Membership m) {
        Membership copy = new Membership(m.job(), m.level(), m.xp(), m.active());
        plugin.accounts().async(() -> store.save(player, copy), () -> { });
    }

    private Membership membership(UUID player, String job) {
        return of(player).get(job);
    }
}
