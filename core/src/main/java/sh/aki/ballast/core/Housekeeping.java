package sh.aki.ballast.core;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Deletes rows nothing reads any more: claimed mail, closed listings, auctions and orders past what price history
 * shows, old pay events and, if asked, old ledger entries. Balances never depend on these rows.
 * Deletes go in small batches, each its own short transaction, so players' payments never wait long behind them.
 * Safe to run on several servers at once: a row is only ever deleted, never changed.
 */
public final class Housekeeping {

    private static final long DAY = 86_400_000L;
    private static final int BATCH = 1_000;

    /** Claimed mail is kept this long, for questions about what arrived. */
    public static final int MAIL_DAYS = 30;
    /** Price history shows up to about four months; this keeps a margin. */
    public static final int TRADE_DAYS = 180;
    public static final int BOOST_DAYS = 90;
    /** The least history-days allowed: tuning reads the last weeks of the ledger. */
    public static final int MIN_HISTORY_DAYS = 30;

    private final EconomyStore store;

    public Housekeeping(EconomyStore store) {
        this.store = store;
    }

    /**
     * @param tables which of mail, listings, auctions, orders and boosts this server has made
     * @param historyDays ledger entries older than this go; 0 keeps them all
     * @return rows deleted per table, only those with any
     */
    public Map<String, Integer> run(long now, Set<String> tables, int historyDays) throws SQLException {
        Map<String, Integer> out = new LinkedHashMap<>();
        String[][] rules = {
            {"mail", "claimed = 1 AND created < ?", Integer.toString(MAIL_DAYS)},
            {"listings", "status <> 'ACTIVE' AND closed < ?", Integer.toString(TRADE_DAYS)},
            {"auctions", "status <> 'ACTIVE' AND ends < ?", Integer.toString(TRADE_DAYS)},
            {"orders", "status <> 'ACTIVE' AND expires < ?", Integer.toString(TRADE_DAYS)},
            {"boosts", "ends < ?", Integer.toString(BOOST_DAYS)},
        };
        for (String[] r : rules) {
            if (tables.contains(r[0])) {
                sweep(out, r[0], r[1], now - Long.parseLong(r[2]) * DAY);
            }
        }
        if (historyDays > 0) {
            sweep(out, "ledger", "at < ?", now - Math.max(MIN_HISTORY_DAYS, historyDays) * DAY);
        }
        return out;
    }

    private void sweep(Map<String, Integer> out, String name, String where, long before) throws SQLException {
        String table = store.table(name);
        int total = 0;
        while (true) {
            int n = store.transaction(tx -> batch(tx.connection(), table, where, before), done -> true);
            total += n;
            if (n < BATCH) {
                break;
            }
        }
        if (total > 0) {
            out.put(name, total);
        }
    }

    /** Finds the ids first: MySQL can't delete with LIMIT from a subquery on the same table. */
    private static int batch(Connection c, String table, String where, long before) throws SQLException {
        List<Long> ids = new ArrayList<>();
        try (PreparedStatement p = c.prepareStatement("SELECT id FROM " + table + " WHERE " + where
                + " ORDER BY id LIMIT " + BATCH)) {
            p.setLong(1, before);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    ids.add(r.getLong(1));
                }
            }
        }
        if (ids.isEmpty()) {
            return 0;
        }
        StringBuilder in = new StringBuilder();
        for (long id : ids) {
            in.append(in.isEmpty() ? "" : ",").append(id);
        }
        try (PreparedStatement p = c.prepareStatement("DELETE FROM " + table + " WHERE id IN (" + in + ")")) {
            p.executeUpdate();
        }
        return ids.size();
    }
}
