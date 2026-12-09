package sh.aki.ballast.core.market;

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
import java.util.List;
import java.util.Map;
import sh.aki.ballast.core.EconomyStore;

/**
 * How prices move overall, from what really sold on the market and at auction. Each day's value compares the
 * week up to that day with the week before, over the things sold in both, weighted by how many sold the week
 * before (a Laspeyres index), and is chained to the value a week earlier. The first week is 100. A week with
 * fewer than {@link #MIN_ITEMS} things in common keeps the value it had.
 */
public final class PriceIndex {

    public static final int MIN_ITEMS = 3;

    /** One day: the value, and how many kinds of things and sales it rests on. */
    public record Point(long day, double value, int items, long sales) {
    }

    private final EconomyStore store;
    private final ZoneId zone;
    private final String table;
    private final boolean auctions;

    public PriceIndex(EconomyStore store, ZoneId zone) {
        this(store, zone, true);
    }

    /** With {@code auctions} false, only market sales count (for servers without the auctions table). */
    public PriceIndex(EconomyStore store, ZoneId zone, boolean auctions) {
        this.store = store;
        this.zone = zone;
        this.auctions = auctions;
        this.table = store.table("price_index");
    }

    public void migrate() throws SQLException {
        store.transaction(tx -> {
            try (Statement s = tx.connection().createStatement()) {
                store.dialect().createTable(s, table,
                        "day BIGINT PRIMARY KEY, "
                                + "v DOUBLE PRECISION NOT NULL, "
                                + "items INT NOT NULL, "
                                + "sales BIGINT NOT NULL");
            }
            return true;
        }, ok -> true);
    }

    /** Works out and keeps the value for {@code day} (an epoch day, normally yesterday), if not done yet. */
    public Point update(long day) throws SQLException {
        Point have = get(day);
        if (have != null) {
            return have;
        }
        Point weekAgo = get(day - 7);
        Map<String, long[]> now = sales(day - 6, day);
        Map<String, long[]> before = sales(day - 13, day - 7);
        double cost0 = 0;
        double cost1 = 0;
        int items = 0;
        long count = 0;
        for (Map.Entry<String, long[]> e : before.entrySet()) {
            long[] b = e.getValue();
            long[] n = now.get(e.getKey());
            if (n == null || b[0] == 0 || n[0] == 0) {
                continue;
            }
            double p0 = (double) b[1] / b[0];
            double p1 = (double) n[1] / n[0];
            cost0 += p0 * b[0];
            cost1 += p1 * b[0];
            items++;
            count += n[0];
        }
        double value;
        if (weekAgo == null) {
            // The first week, or after a gap: carry on from the last value kept rather than starting again at 100.
            Point last = before(day);
            value = last == null ? 100 : last.value();
        } else if (items < MIN_ITEMS || cost0 <= 0) {
            value = weekAgo.value();
        } else {
            value = weekAgo.value() * cost1 / cost0;
        }
        Point p = new Point(day, value, items >= MIN_ITEMS ? items : 0, count);
        store.transaction(tx -> {
            try (PreparedStatement ps = tx.connection().prepareStatement(store.dialect().insertIfAbsent(table,
                    "day, v, items, sales", "?, ?, ?, ?"))) {
                ps.setLong(1, p.day());
                ps.setDouble(2, p.value());
                ps.setInt(3, p.items());
                ps.setLong(4, p.sales());
                return ps.executeUpdate();
            }
        }, n -> true);
        return get(day);
    }

    public Point get(long day) throws SQLException {
        try (Connection c = store.connection(); PreparedStatement ps = c.prepareStatement(
                "SELECT day, v, items, sales FROM " + table + " WHERE day = ?")) {
            ps.setLong(1, day);
            try (ResultSet r = ps.executeQuery()) {
                return r.next() ? new Point(r.getLong(1), r.getDouble(2), r.getInt(3), r.getLong(4)) : null;
            }
        }
    }

    /** The latest value kept before {@code day}, or null. */
    private Point before(long day) throws SQLException {
        try (Connection c = store.connection(); PreparedStatement ps = c.prepareStatement(
                "SELECT day, v, items, sales FROM " + table + " WHERE day < ? ORDER BY day DESC LIMIT 1")) {
            ps.setLong(1, day);
            try (ResultSet r = ps.executeQuery()) {
                return r.next() ? new Point(r.getLong(1), r.getDouble(2), r.getInt(3), r.getLong(4)) : null;
            }
        }
    }

    /** The last {@code limit} values, oldest first. */
    public List<Point> recent(int limit) throws SQLException {
        List<Point> out = new ArrayList<>();
        try (Connection c = store.connection(); PreparedStatement ps = c.prepareStatement(
                "SELECT day, v, items, sales FROM " + table + " ORDER BY day DESC LIMIT ?")) {
            ps.setInt(1, limit);
            try (ResultSet r = ps.executeQuery()) {
                while (r.next()) {
                    out.add(0, new Point(r.getLong(1), r.getDouble(2), r.getInt(3), r.getLong(4)));
                }
            }
        }
        return out;
    }

    /** Count sold and money paid, by item, for days {@code from} to {@code to}. */
    private Map<String, long[]> sales(long from, long to) throws SQLException {
        long start = LocalDate.ofEpochDay(from).atStartOfDay(zone).toInstant().toEpochMilli();
        long end = LocalDate.ofEpochDay(to + 1).atStartOfDay(zone).toInstant().toEpochMilli();
        Map<String, long[]> out = new HashMap<>();
        try (Connection c = store.connection()) {
            add(c, "SELECT item_key, amount, price FROM " + store.table("listings")
                    + " WHERE status = 'SOLD' AND closed >= ? AND closed < ?", start, end, out);
            if (auctions) {
                add(c, "SELECT item_key, amount, bid FROM " + store.table("auctions")
                        + " WHERE status = 'SOLD' AND ends >= ? AND ends < ?", start, end, out);
            }
        }
        return out;
    }

    private static void add(Connection c, String sql, long start, long end, Map<String, long[]> out)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, start);
            ps.setLong(2, end);
            try (ResultSet r = ps.executeQuery()) {
                while (r.next()) {
                    long[] x = out.computeIfAbsent(r.getString(1), k -> new long[2]);
                    x[0] += r.getInt(2);
                    x[1] += r.getLong(3);
                }
            }
        }
    }

    /** The epoch day of a moment, in this index's time zone. */
    public long day(long millis) {
        return LocalDate.ofInstant(Instant.ofEpochMilli(millis), zone).toEpochDay();
    }
}
