package sh.aki.ballast.core.jobs;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import sh.aki.ballast.core.EconomyStore;

/** Pay events, shared by every server. */
public final class BoostStore {

    private final EconomyStore store;
    private final String boosts;

    public BoostStore(EconomyStore store) {
        this.store = store;
        this.boosts = store.table("boosts");
    }

    public void migrate() throws SQLException {
        store.transaction(tx -> {
            try (Statement s = tx.connection().createStatement()) {
                store.dialect().createTable(s, boosts,
                        "id " + store.dialect().autoId() + ", "
                                + "job VARCHAR(32), "
                                + "multiplier DOUBLE PRECISION NOT NULL, "
                                + "starts BIGINT NOT NULL, "
                                + "ends BIGINT NOT NULL, "
                                + "note VARCHAR(128) NOT NULL");
            }
            return true;
        }, ok -> true);
    }

    public long start(String job, double multiplier, long starts, long ends, String note) throws SQLException {
        return store.transaction(tx -> {
            try (PreparedStatement ps = tx.connection().prepareStatement("INSERT INTO " + boosts
                    + " (job, multiplier, starts, ends, note) VALUES (?, ?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, job);
                ps.setDouble(2, multiplier);
                ps.setLong(3, starts);
                ps.setLong(4, ends);
                ps.setString(5, note.length() > 128 ? note.substring(0, 128) : note);
                ps.executeUpdate();
                try (ResultSet r = ps.getGeneratedKeys()) {
                    r.next();
                    return r.getLong(1);
                }
            }
        }, id -> true);
    }

    /** Ends every boost that is on or yet to come. How many were ended. */
    public int stop(long now) throws SQLException {
        return store.transaction(tx -> {
            try (PreparedStatement ps = tx.connection().prepareStatement("UPDATE " + boosts
                    + " SET ends = ? WHERE ends > ?")) {
                ps.setLong(1, now);
                ps.setLong(2, now);
                return ps.executeUpdate();
            }
        }, n -> true);
    }

    /** Boosts that are on, or start later. */
    public List<Boost> current(long now) throws SQLException {
        List<Boost> out = new ArrayList<>();
        try (Connection c = store.connection(); PreparedStatement ps = c.prepareStatement(
                "SELECT id, job, multiplier, starts, ends, note FROM " + boosts + " WHERE ends > ? ORDER BY starts")) {
            ps.setLong(1, now);
            try (ResultSet r = ps.executeQuery()) {
                while (r.next()) {
                    out.add(new Boost(r.getLong(1), r.getString(2), r.getDouble(3), r.getLong(4), r.getLong(5),
                            r.getString(6)));
                }
            }
        }
        return out;
    }

    /** The pay multiplier for a job now: boosts multiply together. */
    public static double multiplier(List<Boost> boosts, String job, long now) {
        double m = 1;
        for (Boost b : boosts) {
            if (b.active(now) && b.covers(job)) {
                m *= b.multiplier();
            }
        }
        return m;
    }
}
