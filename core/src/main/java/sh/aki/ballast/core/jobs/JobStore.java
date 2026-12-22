package sh.aki.ballast.core.jobs;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import sh.aki.ballast.core.EconomyStore;
import sh.aki.ballast.core.Reason;
import sh.aki.ballast.core.Status;

/**
 * Job progress and daily totals per job. Payouts are saved together with the money they pay, in one transaction.
 */
public final class JobStore {

    private final EconomyStore store;
    private final String members;
    private final String stats;
    private final ZoneId zone;

    public JobStore(EconomyStore store, ZoneId zone) {
        this.store = store;
        this.members = store.table("job_members");
        this.stats = store.table("job_stats");
        this.zone = zone;
    }

    public void migrate() throws SQLException {
        store.transaction(tx -> {
            try (Statement s = tx.connection().createStatement()) {
                store.dialect().lockTables(s);
                s.execute("CREATE TABLE IF NOT EXISTS " + members + " ("
                        + "player CHAR(36) NOT NULL, "
                        + "job VARCHAR(32) NOT NULL, "
                        + "level INT NOT NULL, "
                        + "xp BIGINT NOT NULL, "
                        + "active SMALLINT NOT NULL, "
                        + "joined BIGINT NOT NULL, "
                        + "PRIMARY KEY (player, job))");
                s.execute("CREATE TABLE IF NOT EXISTS " + stats + " ("
                        + "day INT NOT NULL, "
                        + "job VARCHAR(32) NOT NULL, "
                        + "money BIGINT NOT NULL, "
                        + "points BIGINT NOT NULL, "
                        + "minutes BIGINT NOT NULL, "
                        + "PRIMARY KEY (day, job))");
            }
            return true;
        }, ok -> true);
    }

    /** Every job the player has been in, joined or left, by job id. */
    public Map<String, Membership> load(UUID player) throws SQLException {
        Map<String, Membership> out = new LinkedHashMap<>();
        try (Connection c = store.connection(); PreparedStatement p = c.prepareStatement(
                "SELECT job, level, xp, active FROM " + members + " WHERE player = ? ORDER BY joined")) {
            p.setString(1, player.toString());
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    out.put(r.getString(1), new Membership(r.getString(1), r.getInt(2), r.getLong(3),
                            r.getInt(4) == 1));
                }
            }
        }
        return out;
    }

    /** Saves whether the player is in the job, keeping their level when they leave and come back. */
    public void save(UUID player, Membership m) throws SQLException {
        store.transaction(tx -> {
            write(tx.connection(), player, m);
            return true;
        }, ok -> true);
    }

    /** Pays and saves a batch of payouts in one transaction. Returns how many were paid. */
    public int pay(List<Payout> payouts) throws SQLException {
        if (payouts.isEmpty()) {
            return 0;
        }
        int day = (int) LocalDate.ofInstant(Instant.ofEpochMilli(store.now()), zone).toEpochDay();
        return store.transaction(tx -> {
            int paid = 0;
            Map<String, long[]> totals = new HashMap<>();
            for (Payout p : payouts) {
                long money = 0;
                if (p.money().amount() > 0) {
                    Status s = tx.deposit(p.player(), p.money(), Reason.JOB, p.job());
                    if (s == Status.OK) {
                        money = p.money().amount();
                        paid++;
                    }
                }
                if (p.level() > 0) {
                    updateProgress(tx.connection(), p);
                }
                long[] t = totals.computeIfAbsent(p.job(), k -> new long[3]);
                t[0] += money;
                t[1] += Math.round(p.points());
                t[2] += p.minutes();
            }
            for (Map.Entry<String, long[]> e : totals.entrySet()) {
                addStats(tx.connection(), day, e.getKey(), e.getValue());
            }
            return paid;
        }, n -> true);
    }

    /** Totals per job over the last {@code days} days, today included. */
    public List<JobStats> stats(int days) throws SQLException {
        int today = (int) LocalDate.ofInstant(Instant.ofEpochMilli(store.now()), zone).toEpochDay();
        List<JobStats> out = new ArrayList<>();
        try (Connection c = store.connection(); PreparedStatement p = c.prepareStatement(
                "SELECT job, SUM(money), SUM(points), SUM(minutes) FROM " + stats
                        + " WHERE day > ? GROUP BY job ORDER BY job")) {
            p.setInt(1, today - days);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    out.add(new JobStats(r.getString(1), r.getLong(2), r.getLong(3), r.getLong(4)));
                }
            }
        }
        return out;
    }

    /** The highest levels in a job: player id, level, xp. */
    public List<Map.Entry<UUID, Integer>> top(String job, int limit) throws SQLException {
        List<Map.Entry<UUID, Integer>> out = new ArrayList<>();
        try (Connection c = store.connection(); PreparedStatement p = c.prepareStatement(
                "SELECT player, level FROM " + members + " WHERE job = ? ORDER BY level DESC, xp DESC LIMIT ?")) {
            p.setString(1, job);
            p.setInt(2, limit);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    out.add(Map.entry(UUID.fromString(r.getString(1)), r.getInt(2)));
                }
            }
        }
        return out;
    }

    private void write(Connection c, UUID player, Membership m) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(store.dialect().insertIfAbsent(members,
                "player, job, level, xp, active, joined", "?, ?, ?, ?, ?, ?"))) {
            p.setString(1, player.toString());
            p.setString(2, m.job());
            p.setInt(3, m.level());
            p.setLong(4, (long) m.xp());
            p.setInt(5, m.active() ? 1 : 0);
            p.setLong(6, store.now());
            if (p.executeUpdate() == 1) {
                return;
            }
        }
        try (PreparedStatement p = c.prepareStatement(
                "UPDATE " + members + " SET level = ?, xp = ?, active = ?, joined = ? WHERE player = ? AND job = ?")) {
            p.setInt(1, m.level());
            p.setLong(2, (long) m.xp());
            p.setInt(3, m.active() ? 1 : 0);
            p.setLong(4, store.now());
            p.setString(5, player.toString());
            p.setString(6, m.job());
            p.executeUpdate();
        }
    }

    private void updateProgress(Connection c, Payout p) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(
                "UPDATE " + members + " SET level = ?, xp = ? WHERE player = ? AND job = ?")) {
            s.setInt(1, p.level());
            s.setLong(2, (long) p.xp());
            s.setString(3, p.player().toString());
            s.setString(4, p.job());
            s.executeUpdate();
        }
    }

    /** Adds to the day's row, making it first if needed. Works the same on every database. */
    private void addStats(Connection c, int day, String job, long[] t) throws SQLException {
        String update = "UPDATE " + stats
                + " SET money = money + ?, points = points + ?, minutes = minutes + ? WHERE day = ? AND job = ?";
        if (run(c, update, t, day, job) == 1) {
            return;
        }
        try (PreparedStatement p = c.prepareStatement(store.dialect().insertIfAbsent(stats,
                "day, job, money, points, minutes", "?, ?, 0, 0, 0"))) {
            p.setInt(1, day);
            p.setString(2, job);
            p.executeUpdate();
        }
        run(c, update, t, day, job);
    }

    private static int run(Connection c, String sql, long[] t, int day, String job) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(sql)) {
            p.setLong(1, t[0]);
            p.setLong(2, t[1]);
            p.setLong(3, t[2]);
            p.setInt(4, day);
            p.setString(5, job);
            return p.executeUpdate();
        }
    }
}
