package sh.aki.ballast.core.market;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.logging.Level;
import sh.aki.ballast.core.EconomyStore;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.Reason;
import sh.aki.ballast.core.Status;

/**
 * Buy orders, shared by every server. Placing one takes the money for all of it; a seller fills part or all of it
 * and is paid from that money, and the items go to the buyer's mailbox. What is not filled is given back when the
 * order is cancelled or runs out. Filling is a conditional update on what is left, so two sellers cannot fill the
 * same part.
 */
public final class OrderStore {

    public record Placed(Status status, long id) {
    }

    /** OK with the order as it was before the fill; NO_ACCOUNT when it is gone or has less left. */
    public record Filled(Status status, BuyOrder order) {
    }

    private final EconomyStore store;
    private final MarketStore market;
    private final String orders;
    private final String accounts;

    public OrderStore(EconomyStore store, MarketStore market) {
        this.store = store;
        this.market = market;
        this.orders = store.table("orders");
        this.accounts = store.table("accounts");
    }

    public void migrate() throws SQLException {
        String p = store.table("");
        store.transaction(tx -> {
            try (Statement s = tx.connection().createStatement()) {
                store.dialect().createTable(s, orders,
                        "id " + store.dialect().autoId() + ", "
                                + "buyer CHAR(36) NOT NULL, "
                                + "item " + store.dialect().longText() + " NOT NULL, "
                                + "item_key VARCHAR(64) NOT NULL, "
                                + "item_name VARCHAR(128) NOT NULL, "
                                + "quantity INT NOT NULL, "
                                + "remaining INT NOT NULL, "
                                + "unit_price BIGINT NOT NULL, "
                                + "created BIGINT NOT NULL, "
                                + "expires BIGINT NOT NULL, "
                                + "status VARCHAR(16) NOT NULL, "
                                + "server VARCHAR(64) NOT NULL",
                        p + "orders_open (status, expires)",
                        p + "orders_key (item_key, status)",
                        p + "orders_buyer (buyer, status)");
            }
            return true;
        }, ok -> true);
    }

    /** Places an order, holding {@code unit × quantity}. {@code item} is one of the item, encoded. */
    public Placed place(UUID buyer, String item, String key, String name, int quantity, Money unit, long expires,
            String server) throws SQLException {
        if (quantity < 1 || unit.amount() < 1) {
            return new Placed(Status.INVALID, 0);
        }
        long total;
        try {
            total = Math.multiplyExact(unit.amount(), quantity);
        } catch (ArithmeticException e) {
            return new Placed(Status.TOO_MUCH, 0);
        }
        return store.transaction(tx -> {
            Status s = tx.withdraw(buyer, Money.of(total), Reason.ORDER, "order:" + name + " ×" + quantity);
            if (s != Status.OK) {
                return new Placed(s, 0);
            }
            try (PreparedStatement p = tx.connection().prepareStatement("INSERT INTO " + orders
                    + " (buyer, item, item_key, item_name, quantity, remaining, unit_price, created, expires, status,"
                    + " server) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?)", Statement.RETURN_GENERATED_KEYS)) {
                p.setString(1, buyer.toString());
                p.setString(2, item);
                p.setString(3, key.toLowerCase(Locale.ROOT));
                p.setString(4, name.length() > 128 ? name.substring(0, 128) : name);
                p.setInt(5, quantity);
                p.setInt(6, quantity);
                p.setLong(7, unit.amount());
                p.setLong(8, store.now());
                p.setLong(9, expires);
                p.setString(10, server);
                p.executeUpdate();
                try (ResultSet r = p.getGeneratedKeys()) {
                    r.next();
                    return new Placed(Status.OK, r.getLong(1));
                }
            }
        }, r -> r.status() == Status.OK);
    }

    /**
     * Sells {@code count} into an order. The caller has already taken the items from the seller and gives them
     * back unless this returns OK. {@code items} is the encoded stacks, mailed to the buyer.
     */
    public Filled fill(long id, UUID seller, int count, List<String> items, double salesFee) throws SQLException {
        return store.transaction(tx -> {
            BuyOrder o = find(tx.connection(), id);
            if (o == null || !"ACTIVE".equals(o.status()) || o.expires() <= store.now() || count < 1) {
                return new Filled(Status.NO_ACCOUNT, o);
            }
            if (o.buyer().equals(seller)) {
                return new Filled(Status.INVALID, o);
            }
            if (o.remaining() < count) {
                return new Filled(Status.TOO_MUCH, o);
            }
            try (PreparedStatement p = tx.connection().prepareStatement("UPDATE " + orders
                    // Status first: MySQL evaluates SET left to right, so it must see remaining before the change.
                    + " SET status = CASE WHEN remaining = ? THEN 'FILLED' ELSE status END, remaining = remaining - ?"
                    + " WHERE id = ? AND status = 'ACTIVE' AND remaining = ?")) {
                p.setInt(1, count);
                p.setInt(2, count);
                p.setLong(3, id);
                p.setInt(4, o.remaining());
                if (p.executeUpdate() != 1) {
                    return new Filled(Status.NO_ACCOUNT, o);
                }
            }
            long total = o.unit().amount() * count;
            long fee = Money.cut(total, salesFee);
            String what = o.name() + " ×" + count;
            if (total - fee > 0) {
                Status s = tx.deposit(seller, Money.of(total - fee), Reason.MARKET, what);
                if (s != Status.OK) {
                    return new Filled(s, o);
                }
            }
            for (String item : items) {
                market.addMail(tx.connection(), o.buyer(), item, what);
            }
            return new Filled(Status.OK, o);
        }, f -> f.status() == Status.OK);
    }

    /** Cancels a buyer's order and gives back the money for what was not filled. */
    public boolean cancel(long id, UUID buyer) throws SQLException {
        return store.transaction(tx -> {
            BuyOrder o = find(tx.connection(), id);
            return o != null && o.buyer().equals(buyer) && close(tx, o, "CANCELLED");
        }, ok -> ok);
    }

    /** Closes orders past their time and gives the rest of their money back. Safe from several servers. */
    public List<BuyOrder> expire(int limit) throws SQLException {
        List<Long> ids = new ArrayList<>();
        try (Connection c = store.connection(); PreparedStatement p = c.prepareStatement(
                "SELECT id FROM " + orders + " WHERE status = 'ACTIVE' AND expires <= ? LIMIT ?")) {
            p.setLong(1, store.now());
            p.setInt(2, limit);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    ids.add(r.getLong(1));
                }
            }
        }
        List<BuyOrder> expired = new ArrayList<>();
        for (long id : ids) {
            try {
                BuyOrder done = store.transaction(tx -> {
                    BuyOrder o = find(tx.connection(), id);
                    return o != null && o.expires() <= store.now() && close(tx, o, "EXPIRED") ? o : null;
                }, o -> o != null);
                if (done != null) {
                    expired.add(done);
                }
            } catch (SQLException | RuntimeException e) {
                EconomyStore.LOG.log(Level.WARNING, "Could not end buy order " + id, e);
            }
        }
        return expired;
    }

    public BuyOrder get(long id) throws SQLException {
        try (Connection c = store.connection()) {
            return find(c, id);
        }
    }

    /** Open orders, optionally for one item kind, best price first. */
    public List<BuyOrder> open(String key, int offset, int limit) throws SQLException {
        String sql = select() + " WHERE o.status = 'ACTIVE' AND o.expires > ?" + (key == null ? "" : " AND o.item_key = ?")
                + " ORDER BY o.unit_price DESC, o.id LIMIT ? OFFSET ?";
        try (Connection c = store.connection(); PreparedStatement p = c.prepareStatement(sql)) {
            int i = 1;
            p.setLong(i++, store.now());
            if (key != null) {
                p.setString(i++, key.toLowerCase(Locale.ROOT));
            }
            p.setInt(i++, limit);
            p.setInt(i, offset);
            return list(p);
        }
    }

    public List<BuyOrder> mine(UUID buyer) throws SQLException {
        try (Connection c = store.connection(); PreparedStatement p = c.prepareStatement(
                select() + " WHERE o.buyer = ? AND o.status = 'ACTIVE' ORDER BY o.id DESC")) {
            p.setString(1, buyer.toString());
            return list(p);
        }
    }

    public int count(UUID buyer) throws SQLException {
        try (Connection c = store.connection(); PreparedStatement p = c.prepareStatement(
                "SELECT COUNT(*) FROM " + orders + " WHERE buyer = ? AND status = 'ACTIVE'")) {
            p.setString(1, buyer.toString());
            try (ResultSet r = p.executeQuery()) {
                r.next();
                return r.getInt(1);
            }
        }
    }

    private boolean close(EconomyStore.Tx tx, BuyOrder o, String status) throws SQLException {
        try (PreparedStatement p = tx.connection().prepareStatement("UPDATE " + orders
                + " SET status = ? WHERE id = ? AND status = 'ACTIVE' AND remaining = ?")) {
            p.setString(1, status);
            p.setLong(2, o.id());
            p.setInt(3, o.remaining());
            if (p.executeUpdate() != 1) {
                return false;
            }
        }
        if (o.remaining() > 0) {
            Status s = tx.deposit(o.buyer(), Money.of(o.unit().amount() * o.remaining()), Reason.ORDER,
                    "refund:" + o.name() + " ×" + o.remaining());
            if (s != Status.OK) {
                throw new SQLException("Could not refund order " + o.id() + ": " + s);
            }
        }
        return true;
    }

    private String select() {
        return "SELECT o.id, o.buyer, a.name, o.item, o.item_key, o.item_name, o.quantity, o.remaining, o.unit_price,"
                + " o.expires, o.status FROM " + orders + " o LEFT JOIN " + accounts + " a ON a.id = o.buyer";
    }

    private BuyOrder find(Connection c, long id) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(select() + " WHERE o.id = ?")) {
            p.setLong(1, id);
            List<BuyOrder> found = list(p);
            return found.isEmpty() ? null : found.getFirst();
        }
    }

    private static List<BuyOrder> list(PreparedStatement p) throws SQLException {
        List<BuyOrder> out = new ArrayList<>();
        try (ResultSet r = p.executeQuery()) {
            while (r.next()) {
                out.add(new BuyOrder(r.getLong(1), UUID.fromString(r.getString(2)), r.getString(3), r.getString(4),
                        r.getString(5), r.getString(6), r.getInt(7), r.getInt(8), Money.of(r.getLong(9)),
                        r.getLong(10), r.getString(11)));
            }
        }
        return out;
    }
}
