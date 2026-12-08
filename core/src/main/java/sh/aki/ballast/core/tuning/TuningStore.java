package sh.aki.ballast.core.tuning;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import sh.aki.ballast.core.EconomyStore;
import sh.aki.ballast.core.Reason;

/** Tuning values, every change to them with its reason, and saved versions, shared by every server. */
public final class TuningStore {

    private static final String DAY = "tune_day";

    private final EconomyStore store;
    private final String knobs;
    private final String log;
    private final String versions;
    private final String meta;
    private final String ledger;
    private final String accounts;

    public TuningStore(EconomyStore store) {
        this.store = store;
        this.knobs = store.table("tuning");
        this.log = store.table("tuning_log");
        this.versions = store.table("tuning_versions");
        this.meta = store.table("meta");
        this.ledger = store.table("ledger");
        this.accounts = store.table("accounts");
    }

    public void migrate() throws SQLException {
        String p = store.table("");
        store.transaction(tx -> {
            try (Statement s = tx.connection().createStatement()) {
                store.dialect().createTable(s, knobs,
                        "k VARCHAR(64) PRIMARY KEY, "
                                + "v DOUBLE PRECISION NOT NULL, "
                                + "mode VARCHAR(16) NOT NULL, "
                                + "updated BIGINT NOT NULL");
                store.dialect().createTable(s, log,
                        "id " + store.dialect().autoId() + ", "
                                + "at BIGINT NOT NULL, "
                                + "k VARCHAR(64) NOT NULL, "
                                + "before_v DOUBLE PRECISION NOT NULL, "
                                + "after_v DOUBLE PRECISION NOT NULL, "
                                + "kind VARCHAR(16) NOT NULL, "
                                + "reason VARCHAR(255) NOT NULL",
                        p + "tuning_log_at (at)");
                store.dialect().createTable(s, versions,
                        "id " + store.dialect().autoId() + ", "
                                + "at BIGINT NOT NULL, "
                                + "note VARCHAR(128) NOT NULL, "
                                + "data " + store.dialect().longText() + " NOT NULL");
            }
            try (PreparedStatement ps = tx.connection().prepareStatement(
                    store.dialect().insertIfAbsent(meta, "k, v", "?, ?"))) {
                ps.setString(1, DAY);
                ps.setString(2, "0");
                ps.executeUpdate();
            }
            return true;
        }, ok -> true);
    }

    /** Every value set so far. Values never set are 1.0 and fixed. */
    public Map<String, Knob> load() throws SQLException {
        Map<String, Knob> out = new TreeMap<>();
        try (Connection c = store.connection(); PreparedStatement ps = c.prepareStatement(
                "SELECT k, v, mode, updated FROM " + knobs)) {
            try (ResultSet r = ps.executeQuery()) {
                while (r.next()) {
                    out.put(r.getString(1), new Knob(r.getString(1), r.getDouble(2), Mode.valueOf(r.getString(3)),
                            r.getLong(4)));
                }
            }
        }
        return out;
    }

    /** Sets a value and its mode, writing down why. {@code kind}: see {@link LogEntry}. */
    public void set(String key, double value, Mode mode, String kind, String reason) throws SQLException {
        store.transaction(tx -> {
            double before = 1.0;
            try (PreparedStatement ps = tx.connection().prepareStatement("SELECT v FROM " + knobs + " WHERE k = ?")) {
                ps.setString(1, key);
                try (ResultSet r = ps.executeQuery()) {
                    if (r.next()) {
                        before = r.getDouble(1);
                    }
                }
            }
            try (PreparedStatement ps = tx.connection().prepareStatement(
                    store.dialect().insertIfAbsent(knobs, "k, v, mode, updated", "?, ?, ?, ?"))) {
                ps.setString(1, key);
                ps.setDouble(2, value);
                ps.setString(3, mode.name());
                ps.setLong(4, store.now());
                ps.executeUpdate();
            }
            try (PreparedStatement ps = tx.connection().prepareStatement(
                    "UPDATE " + knobs + " SET v = ?, mode = ?, updated = ? WHERE k = ?")) {
                ps.setDouble(1, value);
                ps.setString(2, mode.name());
                ps.setLong(3, store.now());
                ps.setString(4, key);
                ps.executeUpdate();
            }
            write(tx.connection(), key, before, value, kind, reason);
            return true;
        }, ok -> true);
    }

    /** Writes down something that changed nothing (a report). */
    public void note(String key, double value, String kind, String reason) throws SQLException {
        store.transaction(tx -> {
            write(tx.connection(), key, value, value, kind, reason);
            return true;
        }, ok -> true);
    }

    private void write(Connection c, String key, double before, double after, String kind, String reason)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + log
                + " (at, k, before_v, after_v, kind, reason) VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setLong(1, store.now());
            ps.setString(2, key);
            ps.setDouble(3, before);
            ps.setDouble(4, after);
            ps.setString(5, kind);
            ps.setString(6, reason.length() > 255 ? reason.substring(0, 255) : reason);
            ps.executeUpdate();
        }
    }

    /** The newest records first. */
    public List<LogEntry> log(int limit) throws SQLException {
        return logAfter(-1, limit, true);
    }

    /** Records newer than {@code id}, oldest first. */
    public List<LogEntry> after(long id, int limit) throws SQLException {
        return logAfter(id, limit, false);
    }

    private List<LogEntry> logAfter(long id, int limit, boolean newestFirst) throws SQLException {
        List<LogEntry> out = new ArrayList<>();
        try (Connection c = store.connection(); PreparedStatement ps = c.prepareStatement(
                "SELECT id, at, k, before_v, after_v, kind, reason FROM " + log + " WHERE id > ? ORDER BY id"
                        + (newestFirst ? " DESC" : "") + " LIMIT ?")) {
            ps.setLong(1, id);
            ps.setInt(2, limit);
            try (ResultSet r = ps.executeQuery()) {
                while (r.next()) {
                    out.add(new LogEntry(r.getLong(1), r.getLong(2), r.getString(3), r.getDouble(4), r.getDouble(5),
                            r.getString(6), r.getString(7)));
                }
            }
        }
        return out;
    }

    public long lastLogId() throws SQLException {
        try (Connection c = store.connection(); PreparedStatement ps = c.prepareStatement(
                "SELECT COALESCE(MAX(id), 0) FROM " + log)) {
            try (ResultSet r = ps.executeQuery()) {
                r.next();
                return r.getLong(1);
            }
        }
    }

    // --- Versions -------------------------------------------------------------------------------------------

    /** Saves the current values. */
    public long saveVersion(String note) throws SQLException {
        Map<String, Knob> now = load();
        StringBuilder data = new StringBuilder();
        for (Knob k : now.values()) {
            if (!data.isEmpty()) {
                data.append(';');
            }
            data.append(k.key()).append('=').append(k.value());
        }
        return store.transaction(tx -> {
            try (PreparedStatement ps = tx.connection().prepareStatement("INSERT INTO " + versions
                    + " (at, note, data) VALUES (?, ?, ?)", Statement.RETURN_GENERATED_KEYS)) {
                ps.setLong(1, store.now());
                ps.setString(2, note.length() > 128 ? note.substring(0, 128) : note);
                ps.setString(3, data.toString());
                ps.executeUpdate();
                try (ResultSet r = ps.getGeneratedKeys()) {
                    r.next();
                    return r.getLong(1);
                }
            }
        }, id -> true);
    }

    public List<Version> versions(int limit) throws SQLException {
        List<Version> out = new ArrayList<>();
        try (Connection c = store.connection(); PreparedStatement ps = c.prepareStatement(
                "SELECT id, at, note, data FROM " + versions + " ORDER BY id DESC LIMIT ?")) {
            ps.setInt(1, limit);
            try (ResultSet r = ps.executeQuery()) {
                while (r.next()) {
                    Map<String, Double> values = new LinkedHashMap<>();
                    for (String pair : r.getString(4).split(";")) {
                        int eq = pair.indexOf('=');
                        if (eq > 0) {
                            values.put(pair.substring(0, eq), Double.parseDouble(pair.substring(eq + 1)));
                        }
                    }
                    out.add(new Version(r.getLong(1), r.getLong(2), r.getString(3), values));
                }
            }
        }
        return out;
    }

    /** Puts back the values of a version, all fixed (hand-set values stay as they are). False if no such version. */
    public boolean restore(long id) throws SQLException {
        Version v = null;
        for (Version each : versions(1_000)) {
            if (each.id() == id) {
                v = each;
            }
        }
        if (v == null) {
            return false;
        }
        Map<String, Knob> now = load();
        for (Map.Entry<String, Double> e : v.values().entrySet()) {
            Knob k = now.get(e.getKey());
            if (k != null && k.mode() == Mode.MANUAL) {
                continue;
            }
            set(e.getKey(), e.getValue(), Mode.FIXED, "ROLLBACK", "back to version " + id);
        }
        for (Knob k : now.values()) {
            if (!v.values().containsKey(k.key()) && k.mode() != Mode.MANUAL) {
                set(k.key(), 1.0, Mode.FIXED, "ROLLBACK", "back to version " + id);
            }
        }
        return true;
    }

    // --- Once a day -----------------------------------------------------------------------------------------

    /**
     * Claims today's tuning run: true for exactly one caller per day, on whichever server asks first.
     */
    public boolean claimDay(long day) throws SQLException {
        return store.transaction(tx -> {
            String last;
            try (PreparedStatement ps = tx.connection().prepareStatement("SELECT v FROM " + meta + " WHERE k = ?")) {
                ps.setString(1, DAY);
                try (ResultSet r = ps.executeQuery()) {
                    last = r.next() ? r.getString(1) : "0";
                }
            }
            if (Long.parseLong(last) >= day) {
                return false;
            }
            try (PreparedStatement ps = tx.connection().prepareStatement(
                    "UPDATE " + meta + " SET v = ? WHERE k = ? AND v = ?")) {
                ps.setString(1, Long.toString(day));
                ps.setString(2, DAY);
                ps.setString(3, last);
                return ps.executeUpdate() == 1;
            }
        }, ok -> ok);
    }

    // --- Measuring the whole economy ------------------------------------------------------------------------

    /** Money made and destroyed since {@code since}, by reason, and all the money there is now. */
    public Flows flows(long since) throws SQLException {
        Map<Reason, Long> in = new EnumMap<>(Reason.class);
        Map<Reason, Long> out = new EnumMap<>(Reason.class);
        try (Connection c = store.connection()) {
            try (PreparedStatement ps = c.prepareStatement("SELECT reason, SUM(amount), CASE WHEN payer IS NULL"
                    + " THEN 1 ELSE 0 END FROM " + ledger + " WHERE at >= ? AND (payer IS NULL OR payee IS NULL)"
                    + " GROUP BY reason, CASE WHEN payer IS NULL THEN 1 ELSE 0 END")) {
                ps.setLong(1, since);
                try (ResultSet r = ps.executeQuery()) {
                    while (r.next()) {
                        Reason reason;
                        try {
                            reason = Reason.valueOf(r.getString(1));
                        } catch (IllegalArgumentException e) {
                            continue;
                        }
                        (r.getInt(3) == 1 ? in : out).merge(reason, r.getLong(2), Long::sum);
                    }
                }
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT COALESCE(SUM(balance), 0), COUNT(*) FROM "
                    + accounts); ResultSet r = ps.executeQuery()) {
                r.next();
                return new Flows(in, out, r.getLong(1), r.getInt(2));
            }
        }
    }
}
