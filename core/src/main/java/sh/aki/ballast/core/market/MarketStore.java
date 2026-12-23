package sh.aki.ballast.core.market;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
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
 * The market, shared by every server on the database, and the mailbox items are delivered through. A listing
 * changes state only with a conditional update (from ACTIVE), so two buyers, or a buyer and the expiry, can never
 * both win it. Money and the item move in the same transaction.
 */
public final class MarketStore {

    public enum Sort { NEWEST, CHEAPEST }

    public record Listed(Status status, long id) {
    }

    public record Bought(Status status, Listing listing) {
    }

    private final EconomyStore store;
    private final String listings;
    private final String mail;
    private final String accounts;

    public MarketStore(EconomyStore store) {
        this.store = store;
        this.listings = store.table("listings");
        this.mail = store.table("mail");
        this.accounts = store.table("accounts");
    }

    public void migrate() throws SQLException {
        String p = store.table("");
        store.transaction(tx -> {
            try (Statement s = tx.connection().createStatement()) {
                store.dialect().createTable(s, listings,
                        "id " + store.dialect().autoId() + ", "
                                + "seller CHAR(36) NOT NULL, "
                                + "item " + store.dialect().longText() + " NOT NULL, "
                                + "item_key VARCHAR(64) NOT NULL, "
                                + "item_name VARCHAR(128) NOT NULL, "
                                + "amount INT NOT NULL, "
                                + "price BIGINT NOT NULL, "
                                + "created BIGINT NOT NULL, "
                                + "expires BIGINT NOT NULL, "
                                + "status VARCHAR(16) NOT NULL, "
                                + "buyer CHAR(36), "
                                + "closed BIGINT, "
                                + "server VARCHAR(64) NOT NULL",
                        p + "listings_open (status, expires)",
                        p + "listings_seller (seller, status)",
                        // Price history: one item's sales by when they sold.
                        p + "listings_item (item_key, status, closed)",
                        // The price index and housekeeping: every sale or close by when.
                        p + "listings_closed (status, closed)");
                store.dialect().createTable(s, mail,
                        "id " + store.dialect().autoId() + ", "
                                + "player CHAR(36) NOT NULL, "
                                + "item " + store.dialect().longText() + " NOT NULL, "
                                + "note VARCHAR(255), "
                                + "created BIGINT NOT NULL, "
                                + "claimed SMALLINT NOT NULL",
                        p + "mail_player (player, claimed)",
                        p + "mail_claimed (claimed, created)");
            }
            return true;
        }, ok -> true);
    }

    /** Puts an item up for sale, paying the listing fee. The caller has already taken the item from the player. */
    public Listed list(UUID seller, String item, String key, String name, int amount, Money price, Money fee,
            long expires, String server) throws SQLException {
        return list(seller, item, key, name, amount, price, fee, expires, server, Integer.MAX_VALUE);
    }

    /** As above, refusing (INVALID with id {@link #LIMIT}) when the seller already has {@code max} listings. */
    public Listed list(UUID seller, String item, String key, String name, int amount, Money price, Money fee,
            long expires, String server, int max) throws SQLException {
        if (amount < 1 || price.amount() < 1) {
            return new Listed(Status.INVALID, 0);
        }
        return store.transaction(tx -> {
            if (full(tx.connection(), seller, max)) {
                return new Listed(Status.INVALID, LIMIT);
            }
            if (fee.amount() > 0) {
                Status s = tx.withdraw(seller, fee, Reason.FEE, "listing");
                if (s != Status.OK) {
                    return new Listed(s, 0);
                }
            }
            try (PreparedStatement p = tx.connection().prepareStatement("INSERT INTO " + listings
                    + " (seller, item, item_key, item_name, amount, price, created, expires, status, server)"
                    + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?)", Statement.RETURN_GENERATED_KEYS)) {
                p.setString(1, seller.toString());
                p.setString(2, item);
                p.setString(3, key.toLowerCase(Locale.ROOT));
                p.setString(4, cut(name, 128));
                p.setInt(5, amount);
                p.setLong(6, price.amount());
                p.setLong(7, store.now());
                p.setLong(8, expires);
                p.setString(9, server);
                p.executeUpdate();
                try (ResultSet r = p.getGeneratedKeys()) {
                    r.next();
                    return new Listed(Status.OK, r.getLong(1));
                }
            }
        }, l -> l.status() == Status.OK);
    }

    /**
     * Lists something from the seller's mailbox: takes it out and lists it in one go, so it can't be both claimed
     * in game and listed. INVALID: no such unclaimed mail of theirs, or (with id {@link #LIMIT}) they already have
     * {@code max} listings. NOT_ENOUGH: can't pay the listing fee.
     */
    public Listed listFromMail(long mailId, UUID seller, String key, String name, int amount, Money price, Money fee,
            long expires, String server, int max) throws SQLException {
        if (amount < 1 || price.amount() < 1) {
            return new Listed(Status.INVALID, 0);
        }
        return store.transaction(tx -> {
            if (full(tx.connection(), seller, max)) {
                return new Listed(Status.INVALID, LIMIT);
            }
            String item = null;
            try (PreparedStatement p = tx.connection().prepareStatement(
                    "SELECT item FROM " + mail + " WHERE id = ? AND player = ? AND claimed = 0")) {
                p.setLong(1, mailId);
                p.setString(2, seller.toString());
                try (ResultSet r = p.executeQuery()) {
                    if (r.next()) {
                        item = r.getString(1);
                    }
                }
            }
            try (PreparedStatement p = tx.connection().prepareStatement(
                    "UPDATE " + mail + " SET claimed = 1 WHERE id = ? AND player = ? AND claimed = 0")) {
                p.setLong(1, mailId);
                p.setString(2, seller.toString());
                if (item == null || p.executeUpdate() != 1) {
                    return new Listed(Status.INVALID, 0);
                }
            }
            if (fee.amount() > 0) {
                Status s = tx.withdraw(seller, fee, Reason.FEE, "listing");
                if (s != Status.OK) {
                    return new Listed(s, 0);
                }
            }
            try (PreparedStatement p = tx.connection().prepareStatement("INSERT INTO " + listings
                    + " (seller, item, item_key, item_name, amount, price, created, expires, status, server)"
                    + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?)", Statement.RETURN_GENERATED_KEYS)) {
                p.setString(1, seller.toString());
                p.setString(2, item);
                p.setString(3, key.toLowerCase(Locale.ROOT));
                p.setString(4, cut(name, 128));
                p.setInt(5, amount);
                p.setLong(6, price.amount());
                p.setLong(7, store.now());
                p.setLong(8, expires);
                p.setString(9, server);
                p.executeUpdate();
                try (ResultSet r = p.getGeneratedKeys()) {
                    r.next();
                    return new Listed(Status.OK, r.getLong(1));
                }
            }
        }, l -> l.status() == Status.OK);
    }

    /**
     * Buys a listing: the buyer pays the price, the seller gets it less the sales fee, and the item goes to the
     * buyer's mailbox. NO_ACCOUNT means the listing is gone (sold, cancelled or expired); INVALID that it is the
     * buyer's own.
     */
    public Bought buy(long id, UUID buyer, double salesFee) throws SQLException {
        return store.transaction(tx -> {
            Listing l = find(tx.connection(), id);
            if (l == null || l.expires() <= store.now()) {
                return new Bought(Status.NO_ACCOUNT, l);
            }
            if (l.seller().equals(buyer)) {
                return new Bought(Status.INVALID, l);
            }
            if (!close(tx.connection(), id, "SOLD", buyer)) {
                return new Bought(Status.NO_ACCOUNT, l);
            }
            long fee = Money.cut(l.price().amount(), salesFee);
            String note = l.name() + " ×" + l.amount();
            Status s = Status.OK;
            if (l.price().amount() - fee > 0) {
                s = tx.transfer(buyer, l.seller(), Money.of(l.price().amount() - fee), Reason.MARKET, note);
            }
            if (s == Status.OK && fee > 0) {
                s = tx.withdraw(buyer, Money.of(fee), Reason.FEE, "market");
            }
            if (s != Status.OK) {
                return new Bought(s, l);
            }
            addMail(tx.connection(), buyer, l.item(), note);
            return new Bought(Status.OK, l);
        }, b -> b.status() == Status.OK);
    }

    /** The id given with INVALID when a seller has as many listings as they may. */
    public static final long LIMIT = -1;

    /**
     * Whether a seller has {@code max} listings already. Locks their account row first, so two listings at once
     * (from the game and the web, say) are counted one after the other.
     */
    private boolean full(Connection c, UUID seller, int max) throws SQLException {
        if (max == Integer.MAX_VALUE) {
            return false;
        }
        try (PreparedStatement p = c.prepareStatement("UPDATE " + accounts + " SET balance = balance WHERE id = ?")) {
            p.setString(1, seller.toString());
            p.executeUpdate();
        }
        try (PreparedStatement p = c.prepareStatement(
                "SELECT COUNT(*) FROM " + listings + " WHERE seller = ? AND status = 'ACTIVE'")) {
            p.setString(1, seller.toString());
            try (ResultSet r = p.executeQuery()) {
                r.next();
                return r.getInt(1) >= max;
            }
        }
    }

    /** An active listing, or null. */
    public Listing listing(long id) throws SQLException {
        try (Connection c = store.connection()) {
            return find(c, id);
        }
    }

    /** Takes a listing down and sends the item back to the seller's mailbox. */
    public boolean cancel(long id, UUID seller) throws SQLException {
        return store.transaction(tx -> {
            Listing l = find(tx.connection(), id);
            if (l == null || !l.seller().equals(seller) || !close(tx.connection(), id, "CANCELLED", null)) {
                return false;
            }
            addMail(tx.connection(), seller, l.item(), l.name() + " ×" + l.amount());
            return true;
        }, ok -> ok);
    }

    /** Closes listings past their time and sends the items back. Safe from several servers at once. */
    public List<Listing> expire(int limit) throws SQLException {
        List<Long> ids = new ArrayList<>();
        try (Connection c = store.connection(); PreparedStatement p = c.prepareStatement(
                "SELECT id FROM " + listings + " WHERE status = 'ACTIVE' AND expires <= ? LIMIT ?")) {
            p.setLong(1, store.now());
            p.setInt(2, limit);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    ids.add(r.getLong(1));
                }
            }
        }
        List<Listing> expired = new ArrayList<>();
        for (long id : ids) {
            try {
                Listing done = store.transaction(tx -> {
                    Listing l = find(tx.connection(), id);
                    if (l == null || !close(tx.connection(), id, "EXPIRED", null)) {
                        return null;
                    }
                    addMail(tx.connection(), l.seller(), l.item(), l.name() + " ×" + l.amount());
                    return l;
                }, l -> l != null);
                if (done != null) {
                    expired.add(done);
                }
            } catch (SQLException | RuntimeException e) {
                EconomyStore.LOG.log(Level.WARNING, "Could not end listing " + id, e);
            }
        }
        return expired;
    }

    /**
     * Open listings, optionally only one item kind or matching a word, a page at a time.
     *
     * @param kinds item kinds that match the word too, such as by their name in another language
     */
    public List<Listing> browse(String key, String search, List<String> kinds, Sort sort, int offset, int limit)
            throws SQLException {
        StringBuilder sql = new StringBuilder(select()).append(" WHERE l.status = 'ACTIVE' AND l.expires > ?");
        if (key != null) {
            sql.append(" AND l.item_key = ?");
        }
        if (search != null) {
            sql.append(" AND (l.item_key LIKE ? OR LOWER(l.item_name) LIKE ?");
            if (!kinds.isEmpty()) {
                sql.append(" OR l.item_key IN (?").append(", ?".repeat(kinds.size() - 1)).append(")");
            }
            sql.append(")");
        }
        sql.append(sort == Sort.CHEAPEST ? " ORDER BY l.price * 1.0 / l.amount, l.id" : " ORDER BY l.id DESC");
        sql.append(" LIMIT ? OFFSET ?");
        try (Connection c = store.connection(); PreparedStatement p = c.prepareStatement(sql.toString())) {
            int i = 1;
            p.setLong(i++, store.now());
            if (key != null) {
                p.setString(i++, key.toLowerCase(Locale.ROOT));
            }
            if (search != null) {
                String like = "%" + search.toLowerCase(Locale.ROOT).replace("%", "").replace("_", "") + "%";
                p.setString(i++, like);
                p.setString(i++, like);
                for (String kind : kinds) {
                    p.setString(i++, kind);
                }
            }
            p.setInt(i++, limit);
            p.setInt(i, offset);
            return listings(p);
        }
    }

    /** A player's open listings, newest first. */
    public List<Listing> mine(UUID seller) throws SQLException {
        try (Connection c = store.connection(); PreparedStatement p = c.prepareStatement(
                select() + " WHERE l.seller = ? AND l.status = 'ACTIVE' ORDER BY l.id DESC")) {
            p.setString(1, seller.toString());
            return listings(p);
        }
    }

    public int count(UUID seller) throws SQLException {
        try (Connection c = store.connection(); PreparedStatement p = c.prepareStatement(
                "SELECT COUNT(*) FROM " + listings + " WHERE seller = ? AND status = 'ACTIVE'")) {
            p.setString(1, seller.toString());
            try (ResultSet r = p.executeQuery()) {
                r.next();
                return r.getInt(1);
            }
        }
    }

    /** The average price of one item of this kind over its last sales, or -1 with none. */
    public double recentUnitPrice(String key, int sales) throws SQLException {
        try (Connection c = store.connection(); PreparedStatement p = c.prepareStatement(
                "SELECT price, amount FROM " + listings + " WHERE item_key = ? AND status = 'SOLD'"
                        + " ORDER BY closed DESC LIMIT ?")) {
            p.setString(1, key.toLowerCase(Locale.ROOT));
            p.setInt(2, sales);
            double sum = 0;
            int n = 0;
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    sum += r.getLong(1) / (double) r.getInt(2);
                    n++;
                }
            }
            return n == 0 ? -1 : sum / n;
        }
    }

    // --- Mailbox ----------------------------------------------------------------------------------------------

    /** Puts an item in a player's mailbox in its own transaction. */
    public void send(UUID player, String item, String note) throws SQLException {
        store.transaction(tx -> {
            addMail(tx.connection(), player, item, note);
            return true;
        }, ok -> true);
    }

    public List<Mail> mail(UUID player, int limit) throws SQLException {
        List<Mail> out = new ArrayList<>();
        try (Connection c = store.connection(); PreparedStatement p = c.prepareStatement(
                "SELECT id, item, note, created FROM " + mail + " WHERE player = ? AND claimed = 0 ORDER BY id LIMIT ?")) {
            p.setString(1, player.toString());
            p.setInt(2, limit);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    out.add(new Mail(r.getLong(1), r.getString(2), r.getString(3), r.getLong(4)));
                }
            }
        }
        return out;
    }

    public int mailCount(UUID player) throws SQLException {
        try (Connection c = store.connection(); PreparedStatement p = c.prepareStatement(
                "SELECT COUNT(*) FROM " + mail + " WHERE player = ? AND claimed = 0")) {
            p.setString(1, player.toString());
            try (ResultSet r = p.executeQuery()) {
                r.next();
                return r.getInt(1);
            }
        }
    }

    /** Marks mail taken. True only for the one call that took it, so it is handed out once. */
    public boolean claim(long id, UUID player) throws SQLException {
        return store.transaction(tx -> {
            try (PreparedStatement p = tx.connection().prepareStatement(
                    "UPDATE " + mail + " SET claimed = 1 WHERE id = ? AND player = ? AND claimed = 0")) {
                p.setLong(1, id);
                p.setString(2, player.toString());
                return p.executeUpdate() == 1;
            }
        }, ok -> ok);
    }

    // --- Helpers ----------------------------------------------------------------------------------------------

    private String select() {
        return "SELECT l.id, l.seller, a.name, l.item, l.item_key, l.item_name, l.amount, l.price, l.created,"
                + " l.expires FROM " + listings + " l LEFT JOIN " + accounts + " a ON a.id = l.seller";
    }

    private Listing find(Connection c, long id) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(select() + " WHERE l.id = ? AND l.status = 'ACTIVE'")) {
            p.setLong(1, id);
            List<Listing> l = listings(p);
            return l.isEmpty() ? null : l.getFirst();
        }
    }

    private boolean close(Connection c, long id, String status, UUID buyer) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("UPDATE " + listings
                + " SET status = ?, buyer = ?, closed = ? WHERE id = ? AND status = 'ACTIVE'")) {
            p.setString(1, status);
            if (buyer == null) {
                p.setNull(2, Types.CHAR);
            } else {
                p.setString(2, buyer.toString());
            }
            p.setLong(3, store.now());
            p.setLong(4, id);
            return p.executeUpdate() == 1;
        }
    }

    void addMail(Connection c, UUID player, String item, String note) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("INSERT INTO " + mail
                + " (player, item, note, created, claimed) VALUES (?, ?, ?, ?, 0)")) {
            p.setString(1, player.toString());
            p.setString(2, item);
            p.setString(3, cut(note, 255));
            p.setLong(4, store.now());
            p.executeUpdate();
        }
    }

    private static List<Listing> listings(PreparedStatement p) throws SQLException {
        List<Listing> out = new ArrayList<>();
        try (ResultSet r = p.executeQuery()) {
            while (r.next()) {
                out.add(new Listing(r.getLong(1), UUID.fromString(r.getString(2)), r.getString(3), r.getString(4),
                        r.getString(5), r.getString(6), r.getInt(7), Money.of(r.getLong(8)), r.getLong(9),
                        r.getLong(10)));
            }
        }
        return out;
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
