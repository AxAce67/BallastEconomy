package sh.aki.ballast.core.market;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import sh.aki.ballast.core.EconomyStore;

/** What an item really sold for, from market sales and auctions, a day or a week at a time. */
public final class PriceHistory {

    /**
     * One stretch of time. {@code unit} is the average price of one item, weighted by how many sold; NaN with
     * no sales.
     */
    public record Point(LocalDate from, double unit, long sold, long money) {
    }

    private final EconomyStore store;
    private final ZoneId zone;
    private final boolean auctions;

    public PriceHistory(EconomyStore store, ZoneId zone) {
        this(store, zone, true);
    }

    /** With {@code auctions} false, only market sales count (for servers without the auctions table). */
    public PriceHistory(EconomyStore store, ZoneId zone, boolean auctions) {
        this.store = store;
        this.zone = zone;
        this.auctions = auctions;
    }

    /** {@code count} stretches of {@code days} days each, oldest first, the last one ending today. */
    public List<Point> history(String key, int count, int days) throws SQLException {
        LocalDate today = LocalDate.ofInstant(Instant.ofEpochMilli(store.now()), zone);
        LocalDate first = today.minusDays((long) count * days - 1);
        long since = first.atStartOfDay(zone).toInstant().toEpochMilli();
        long[] sold = new long[count];
        long[] money = new long[count];
        String k = key.toLowerCase(Locale.ROOT);
        try (Connection c = store.connection()) {
            collect(c, "SELECT closed, price, amount FROM " + store.table("listings")
                    + " WHERE item_key = ? AND status = 'SOLD' AND closed >= ?", k, since, first, days, sold, money);
            if (auctions) {
                collect(c, "SELECT ends, bid, amount FROM " + store.table("auctions")
                        + " WHERE item_key = ? AND status = 'SOLD' AND ends >= ?", k, since, first, days, sold, money);
            }
        }
        List<Point> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            out.add(new Point(first.plusDays((long) i * days), sold[i] == 0 ? Double.NaN : money[i] / (double) sold[i],
                    sold[i], money[i]));
        }
        return out;
    }

    private void collect(Connection c, String sql, String key, long since, LocalDate first, int days, long[] sold,
            long[] money) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, key);
            ps.setLong(2, since);
            try (ResultSet r = ps.executeQuery()) {
                while (r.next()) {
                    LocalDate day = LocalDate.ofInstant(Instant.ofEpochMilli(r.getLong(1)), zone);
                    int i = (int) ((day.toEpochDay() - first.toEpochDay()) / days);
                    if (i >= 0 && i < sold.length) {
                        sold[i] += r.getInt(3);
                        money[i] += r.getLong(2);
                    }
                }
            }
        }
    }
}
