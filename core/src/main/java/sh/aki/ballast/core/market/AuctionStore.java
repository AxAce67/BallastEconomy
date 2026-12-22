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
 * Auctions, shared by every server. A bid takes the money from the bidder at once and gives the previous bid back,
 * so the winner can always pay. Every change to an auction is a conditional update on the bid it saw, so two
 * bids at the same moment cannot both win. Items arrive through the market's mailbox.
 */
public final class AuctionStore {

    /** OK, or why the bid failed; {@code minimum} is the lowest bid that would be accepted now. */
    public record Bid(Status status, Auction auction, long minimum) {
    }

    private final EconomyStore store;
    private final MarketStore market;
    private final String auctions;
    private final String accounts;

    public AuctionStore(EconomyStore store, MarketStore market) {
        this.store = store;
        this.market = market;
        this.auctions = store.table("auctions");
        this.accounts = store.table("accounts");
    }

    public void migrate() throws SQLException {
        String p = store.table("");
        store.transaction(tx -> {
            try (Statement s = tx.connection().createStatement()) {
                store.dialect().createTable(s, auctions,
                        "id " + store.dialect().autoId() + ", "
                                + "seller CHAR(36) NOT NULL, "
                                + "item " + store.dialect().longText() + " NOT NULL, "
                                + "item_key VARCHAR(64) NOT NULL, "
                                + "item_name VARCHAR(128) NOT NULL, "
                                + "amount INT NOT NULL, "
                                + "start_price BIGINT NOT NULL, "
                                + "bid BIGINT, "
                                + "bidder CHAR(36), "
                                + "created BIGINT NOT NULL, "
                                + "ends BIGINT NOT NULL, "
                                + "status VARCHAR(16) NOT NULL, "
                                + "server VARCHAR(64) NOT NULL",
                        p + "auctions_open (status, ends)",
                        p + "auctions_seller (seller, status)",
                        p + "auctions_item (item_key, status, ends)");
            }
            return true;
        }, ok -> true);
    }

    /** Starts an auction. The caller has already taken the item from the player. */
    public long start(UUID seller, String item, String key, String name, int amount, Money start, long ends,
            String server) throws SQLException {
        return store.transaction(tx -> {
            try (PreparedStatement p = tx.connection().prepareStatement("INSERT INTO " + auctions
                    + " (seller, item, item_key, item_name, amount, start_price, created, ends, status, server)"
                    + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?)", Statement.RETURN_GENERATED_KEYS)) {
                p.setString(1, seller.toString());
                p.setString(2, item);
                p.setString(3, key.toLowerCase(Locale.ROOT));
                p.setString(4, name.length() > 128 ? name.substring(0, 128) : name);
                p.setInt(5, amount);
                p.setLong(6, start.amount());
                p.setLong(7, store.now());
                p.setLong(8, ends);
                p.setString(9, server);
                p.executeUpdate();
                try (ResultSet r = p.getGeneratedKeys()) {
                    r.next();
                    return r.getLong(1);
                }
            }
        }, id -> true);
    }

    /**
     * Bids on an auction. A bid in the last {@code extendMillis} pushes the end back to that long from now, so no
     * one wins by bidding at the last second. NO_ACCOUNT: the auction is over. INVALID: your own auction, or you
     * are already the highest bidder. TOO_MUCH: too low (see minimum). NOT_ENOUGH: not enough money.
     */
    public Bid bid(long id, UUID bidder, Money amount, double step, long extendMillis) throws SQLException {
        return store.transaction(tx -> {
            Auction a = find(tx.connection(), id);
            long now = store.now();
            if (a == null || !"ACTIVE".equals(a.status()) || a.ends() <= now) {
                return new Bid(Status.NO_ACCOUNT, a, 0);
            }
            long minimum = a.minimumBid(step);
            if (a.seller().equals(bidder) || bidder.equals(a.bidder())) {
                return new Bid(Status.INVALID, a, minimum);
            }
            if (amount.amount() < minimum) {
                return new Bid(Status.TOO_MUCH, a, minimum);
            }
            long ends = Math.max(a.ends(), now + extendMillis);
            try (PreparedStatement p = tx.connection().prepareStatement("UPDATE " + auctions
                    + " SET bid = ?, bidder = ?, ends = ? WHERE id = ? AND status = 'ACTIVE' AND COALESCE(bid, -1) = ?")) {
                p.setLong(1, amount.amount());
                p.setString(2, bidder.toString());
                p.setLong(3, ends);
                p.setLong(4, id);
                p.setLong(5, a.bid() == null ? -1 : a.bid().amount());
                if (p.executeUpdate() != 1) {
                    return new Bid(Status.NO_ACCOUNT, a, minimum);
                }
            }
            String what = a.name() + " ×" + a.amount();
            Status s = tx.withdraw(bidder, amount, Reason.AUCTION, "bid:" + what);
            if (s == Status.OK && a.bidder() != null) {
                s = tx.deposit(a.bidder(), a.bid(), Reason.AUCTION, "outbid:" + what);
            }
            return new Bid(s, a, minimum);
        }, b -> b.status() == Status.OK);
    }

    /** Takes an auction down before anyone bids, and sends the item back. */
    public boolean cancel(long id, UUID seller) throws SQLException {
        return store.transaction(tx -> {
            Auction a = find(tx.connection(), id);
            if (a == null || !a.seller().equals(seller) || a.bidder() != null
                    || !close(tx.connection(), id, "CANCELLED", -1)) {
                return false;
            }
            market.addMail(tx.connection(), seller, a.item(), a.name() + " ×" + a.amount());
            return true;
        }, ok -> ok);
    }

    /**
     * Ends auctions past their time: the item to the winner and the bid (less the fee) to the seller, or the item
     * back to the seller with no bids. Safe from several servers at once.
     */
    public List<Auction> settle(double salesFee, int limit) throws SQLException {
        List<Long> ids = new ArrayList<>();
        try (Connection c = store.connection(); PreparedStatement p = c.prepareStatement(
                "SELECT id FROM " + auctions + " WHERE status = 'ACTIVE' AND ends <= ? LIMIT ?")) {
            p.setLong(1, store.now());
            p.setInt(2, limit);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    ids.add(r.getLong(1));
                }
            }
        }
        List<Auction> ended = new ArrayList<>();
        for (long id : ids) {
            try {
                Auction done = store.transaction(tx -> {
                    Auction a = find(tx.connection(), id);
                    if (a == null || a.ends() > store.now()) {
                        return null;
                    }
                    boolean sold = a.bidder() != null;
                    if (!close(tx.connection(), id, sold ? "SOLD" : "UNSOLD", sold ? a.bid().amount() : -1)) {
                        return null;
                    }
                    String what = a.name() + " ×" + a.amount();
                    if (sold) {
                        long fee = Money.cut(a.bid().amount(), salesFee);
                        if (a.bid().amount() - fee > 0) {
                            Status s = tx.deposit(a.seller(), Money.of(a.bid().amount() - fee), Reason.MARKET, what);
                            if (s != Status.OK) {
                                throw new SQLException("Could not pay the seller of auction " + id + ": " + s);
                            }
                        }
                        market.addMail(tx.connection(), a.bidder(), a.item(), what);
                    } else {
                        market.addMail(tx.connection(), a.seller(), a.item(), what);
                    }
                    return new Auction(a.id(), a.seller(), a.sellerName(), a.item(), a.key(), a.name(), a.amount(),
                            a.start(), a.bid(), a.bidder(), a.bidderName(), a.ends(), sold ? "SOLD" : "UNSOLD");
                }, a -> a != null);
                if (done != null) {
                    ended.add(done);
                }
            } catch (SQLException | RuntimeException e) {
                EconomyStore.LOG.log(Level.WARNING, "Could not end auction " + id, e);
            }
        }
        return ended;
    }

    public Auction get(long id) throws SQLException {
        try (Connection c = store.connection()) {
            return find(c, id);
        }
    }

    /** Running auctions, ending soonest first. */
    public List<Auction> open(int offset, int limit) throws SQLException {
        try (Connection c = store.connection(); PreparedStatement p = c.prepareStatement(select()
                + " WHERE x.status = 'ACTIVE' AND x.ends > ? ORDER BY x.ends, x.id LIMIT ? OFFSET ?")) {
            p.setLong(1, store.now());
            p.setInt(2, limit);
            p.setInt(3, offset);
            return list(p);
        }
    }

    /** A player's running auctions and the ones they lead. */
    public List<Auction> mine(UUID player) throws SQLException {
        try (Connection c = store.connection(); PreparedStatement p = c.prepareStatement(select()
                + " WHERE x.status = 'ACTIVE' AND (x.seller = ? OR x.bidder = ?) ORDER BY x.ends")) {
            p.setString(1, player.toString());
            p.setString(2, player.toString());
            return list(p);
        }
    }

    public int count(UUID seller) throws SQLException {
        try (Connection c = store.connection(); PreparedStatement p = c.prepareStatement(
                "SELECT COUNT(*) FROM " + auctions + " WHERE seller = ? AND status = 'ACTIVE'")) {
            p.setString(1, seller.toString());
            try (ResultSet r = p.executeQuery()) {
                r.next();
                return r.getInt(1);
            }
        }
    }

    private String select() {
        return "SELECT x.id, x.seller, s.name, x.item, x.item_key, x.item_name, x.amount, x.start_price, x.bid,"
                + " x.bidder, b.name, x.ends, x.status FROM " + auctions + " x"
                + " LEFT JOIN " + accounts + " s ON s.id = x.seller LEFT JOIN " + accounts + " b ON b.id = x.bidder";
    }

    private Auction find(Connection c, long id) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(select() + " WHERE x.id = ?")) {
            p.setLong(1, id);
            List<Auction> found = list(p);
            return found.isEmpty() ? null : found.getFirst();
        }
    }

    /** Moves an auction from ACTIVE to a final state, provided the bid is still the one we saw. */
    private boolean close(Connection c, long id, String status, long bid) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("UPDATE " + auctions
                + " SET status = ? WHERE id = ? AND status = 'ACTIVE' AND COALESCE(bid, -1) = ?")) {
            p.setString(1, status);
            p.setLong(2, id);
            p.setLong(3, bid);
            return p.executeUpdate() == 1;
        }
    }

    private static List<Auction> list(PreparedStatement p) throws SQLException {
        List<Auction> out = new ArrayList<>();
        try (ResultSet r = p.executeQuery()) {
            while (r.next()) {
                long bid = r.getLong(9);
                boolean hasBid = !r.wasNull();
                String bidder = r.getString(10);
                out.add(new Auction(r.getLong(1), UUID.fromString(r.getString(2)), r.getString(3), r.getString(4),
                        r.getString(5), r.getString(6), r.getInt(7), Money.of(r.getLong(8)),
                        hasBid ? Money.of(bid) : null, bidder == null ? null : UUID.fromString(bidder),
                        r.getString(11), r.getLong(12), r.getString(13)));
            }
        }
        return out;
    }
}
