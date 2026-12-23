package sh.aki.ballast.core.shop;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import sh.aki.ballast.core.EconomyStore;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.Reason;
import sh.aki.ballast.core.Status;

/**
 * Chest shops: where they are and what they trade, for the shop list on every server. The goods themselves stay
 * in the chest on its own server; only the money goes through here.
 */
public final class ShopStore {

    private final EconomyStore store;
    private final String shops;
    private final String accounts;
    private final String shown;

    public ShopStore(EconomyStore store) {
        this.store = store;
        this.shops = store.table("shops");
        this.accounts = store.table("accounts");
        this.shown = store.table("shops_on_map");
    }

    public void migrate() throws SQLException {
        String p = store.table("");
        store.transaction(tx -> {
            try (Statement s = tx.connection().createStatement()) {
                store.dialect().createTable(s, shops,
                        "id " + store.dialect().autoId() + ", "
                                + "owner CHAR(36) NOT NULL, "
                                + "server VARCHAR(64) NOT NULL, "
                                + "world VARCHAR(64) NOT NULL, "
                                + "x INT NOT NULL, y INT NOT NULL, z INT NOT NULL, "
                                + "item " + store.dialect().longText() + " NOT NULL, "
                                + "item_key VARCHAR(64) NOT NULL, "
                                + "item_name VARCHAR(128) NOT NULL, "
                                + "amount INT NOT NULL, "
                                + "price BIGINT NOT NULL, "
                                + "selling SMALLINT NOT NULL, "
                                + "created BIGINT NOT NULL",
                        p + "shops_owner (owner)",
                        p + "shops_key (item_key)",
                        p + "shops_place (server, world, x, y, z)");
                // Its own table, so databases of earlier versions need no new column.
                store.dialect().createTable(s, shown, "id BIGINT NOT NULL PRIMARY KEY");
            }
            return true;
        }, ok -> true);
    }

    public long create(UUID owner, String server, String world, int x, int y, int z, String item, String key,
            String name, int amount, Money price, boolean selling) throws SQLException {
        return store.transaction(tx -> {
            try (PreparedStatement p = tx.connection().prepareStatement("INSERT INTO " + shops
                    + " (owner, server, world, x, y, z, item, item_key, item_name, amount, price, selling, created)"
                    + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS)) {
                p.setString(1, owner.toString());
                p.setString(2, server);
                p.setString(3, world);
                p.setInt(4, x);
                p.setInt(5, y);
                p.setInt(6, z);
                p.setString(7, item);
                p.setString(8, key.toLowerCase(Locale.ROOT));
                p.setString(9, name.length() > 128 ? name.substring(0, 128) : name);
                p.setInt(10, amount);
                p.setLong(11, price.amount());
                p.setInt(12, selling ? 1 : 0);
                p.setLong(13, store.now());
                p.executeUpdate();
                try (ResultSet r = p.getGeneratedKeys()) {
                    r.next();
                    return r.getLong(1);
                }
            }
        }, id -> true);
    }

    public void delete(long id) throws SQLException {
        store.transaction(tx -> {
            try (PreparedStatement p = tx.connection().prepareStatement("DELETE FROM " + shops + " WHERE id = ?")) {
                p.setLong(1, id);
                p.executeUpdate();
            }
            return hide(tx.connection(), id);
        }, n -> true);
    }

    /** Puts a shop on the web map or takes it off. */
    public void onMap(long id, boolean on) throws SQLException {
        store.transaction(tx -> {
            int n = hide(tx.connection(), id);
            if (on) {
                try (PreparedStatement p = tx.connection().prepareStatement("INSERT INTO " + shown
                        + " (id) VALUES (?)")) {
                    p.setLong(1, id);
                    n = p.executeUpdate();
                }
            }
            return n;
        }, n -> true);
    }

    private int hide(Connection c, long id) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("DELETE FROM " + shown + " WHERE id = ?")) {
            p.setLong(1, id);
            return p.executeUpdate();
        }
    }

    /** This server's shops whose owners want them on the map. */
    public List<Shop> onMap(String server) throws SQLException {
        return query(" WHERE s.server = ? AND m.id IS NOT NULL ORDER BY s.id", p -> p.setString(1, server));
    }

    public Shop get(long id) throws SQLException {
        List<Shop> found = query(" WHERE s.id = ?", p -> p.setLong(1, id));
        return found.isEmpty() ? null : found.getFirst();
    }

    public List<Shop> owned(UUID owner) throws SQLException {
        return query(" WHERE s.owner = ? ORDER BY s.id", p -> p.setString(1, owner.toString()));
    }

    /** Shops trading this item, on any server, cheapest per item first. */
    public List<Shop> find(String key, boolean selling, int limit) throws SQLException {
        return query(" WHERE s.item_key = ? AND s.selling = ? ORDER BY s.price * 1.0 / s.amount"
                + (selling ? "" : " DESC") + " LIMIT ?", p -> {
                    p.setString(1, key.toLowerCase(Locale.ROOT));
                    p.setInt(2, selling ? 1 : 0);
                    p.setInt(3, limit);
                });
    }

    /**
     * Pays for {@code times} trades at a shop: from the player to the owner when the shop sells, the other way
     * when it buys. The sales fee is kept by the server.
     */
    public Status pay(Shop shop, UUID player, int times, double salesFee) throws SQLException {
        long total = Math.multiplyExact(shop.price().amount(), times);
        long fee = Money.cut(total, salesFee);
        UUID from = shop.selling() ? player : shop.owner();
        UUID to = shop.selling() ? shop.owner() : player;
        String note = "shop:" + shop.name() + " ×" + Math.multiplyExact(shop.amount(), times);
        return store.transaction(tx -> {
            Status s = Status.OK;
            if (total - fee > 0) {
                s = tx.transfer(from, to, Money.of(total - fee), Reason.MARKET, note);
            }
            if (s == Status.OK && fee > 0) {
                s = tx.withdraw(from, Money.of(fee), Reason.FEE, "shop");
            }
            return s;
        }, s -> s == Status.OK);
    }

    @FunctionalInterface
    private interface Binder {
        void bind(PreparedStatement p) throws SQLException;
    }

    private List<Shop> query(String where, Binder binder) throws SQLException {
        String sql = "SELECT s.id, s.owner, a.name, s.server, s.world, s.x, s.y, s.z, s.item, s.item_key, s.item_name,"
                + " s.amount, s.price, s.selling, m.id FROM " + shops + " s LEFT JOIN " + accounts + " a ON a.id = s.owner"
                + " LEFT JOIN " + shown + " m ON m.id = s.id"
                + where;
        List<Shop> out = new ArrayList<>();
        try (Connection c = store.connection(); PreparedStatement p = c.prepareStatement(sql)) {
            binder.bind(p);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    out.add(new Shop(r.getLong(1), UUID.fromString(r.getString(2)), r.getString(3), r.getString(4),
                            r.getString(5), r.getInt(6), r.getInt(7), r.getInt(8), r.getString(9), r.getString(10),
                            r.getString(11), r.getInt(12), Money.of(r.getLong(13)), r.getInt(14) == 1,
                            r.getObject(15) != null));
                }
            }
        }
        return out;
    }
}
