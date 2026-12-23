package sh.aki.ballast.core.land;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import sh.aki.ballast.core.EconomyStore;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.Reason;
import sh.aki.ballast.core.Status;

/**
 * Selling land and renting out plots of it. Every change checks that the land, sale or plot is still as the caller
 * saw it, and money moves in the same transaction.
 */
public final class LandTrade {

    private final EconomyStore store;
    private final LandStore lands;
    private final String claims;
    private final String people;
    private final String sales;
    private final String plots;
    private final String accounts;

    public LandTrade(EconomyStore store, LandStore lands) {
        this.store = store;
        this.lands = lands;
        this.claims = store.table("claims");
        this.people = store.table("claim_people");
        this.sales = store.table("land_sales");
        this.plots = store.table("plots");
        this.accounts = store.table("accounts");
    }

    // --- Selling land ---------------------------------------------------------------------------------------

    /** Puts land up for sale. False when it isn't {@code owner}'s (any more). */
    public boolean offer(long claimId, UUID owner, Money price) throws SQLException {
        return store.transaction(tx -> {
            if (!owner.equals(ownerOf(tx.connection(), claimId))) {
                return false;
            }
            try (PreparedStatement ps = tx.connection().prepareStatement("DELETE FROM " + sales
                    + " WHERE claim_id = ?")) {
                ps.setLong(1, claimId);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = tx.connection().prepareStatement("INSERT INTO " + sales
                    + " (claim_id, price, since) VALUES (?, ?, ?)")) {
                ps.setLong(1, claimId);
                ps.setLong(2, price.amount());
                ps.setLong(3, store.now());
                ps.executeUpdate();
            }
            return true;
        }, ok -> true);
    }

    public void withdraw(long claimId) throws SQLException {
        store.transaction(tx -> {
            try (PreparedStatement ps = tx.connection().prepareStatement("DELETE FROM " + sales
                    + " WHERE claim_id = ?")) {
                ps.setLong(1, claimId);
                return ps.executeUpdate();
            }
        }, n -> true);
    }

    /** Land for sale on every server, cheapest first. */
    public List<Sale> forSale(int limit) throws SQLException {
        List<long[]> rows = new ArrayList<>();
        try (Connection c = store.connection(); PreparedStatement ps = c.prepareStatement(
                "SELECT claim_id, price, since FROM " + sales + " ORDER BY price LIMIT ?")) {
            ps.setInt(1, limit);
            try (ResultSet r = ps.executeQuery()) {
                while (r.next()) {
                    rows.add(new long[] {r.getLong(1), r.getLong(2), r.getLong(3)});
                }
            }
        }
        List<Sale> out = new ArrayList<>();
        for (long[] row : rows) {
            Claim c = lands.get(row[0]);
            if (c != null) {
                out.add(new Sale(c, Money.of(row[1]), row[2]));
            }
        }
        return out;
    }

    public Money price(long claimId) throws SQLException {
        try (Connection c = store.connection(); PreparedStatement ps = c.prepareStatement(
                "SELECT price FROM " + sales + " WHERE claim_id = ?")) {
            ps.setLong(1, claimId);
            try (ResultSet r = ps.executeQuery()) {
                return r.next() ? Money.of(r.getLong(1)) : null;
            }
        }
    }

    /**
     * Buys land at the price the buyer saw. The seller gets it less the fee; the land's roles are cleared and its
     * plots stay rented, their rent now going to the buyer. NO_ACCOUNT: not for sale at that price any more.
     * INVALID: your own land. TOO_MUCH: you have as much land as you may.
     */
    public Status buy(Claim seen, UUID buyer, Money price, double fee, int maxClaims) throws SQLException {
        return store.transaction(tx -> {
            Claim c = lands.get(tx.connection(), seen.id());
            // Same owner and the same land: it may have been resized since the buyer looked.
            if (c == null || c.owner() == null || !c.owner().equals(seen.owner()) || !c.box().equals(seen.box())) {
                return Status.NO_ACCOUNT;
            }
            if (c.owner().equals(buyer)) {
                return Status.INVALID;
            }
            try (PreparedStatement ps = tx.connection().prepareStatement("DELETE FROM " + sales
                    + " WHERE claim_id = ? AND price = ?")) {
                ps.setLong(1, c.id());
                ps.setLong(2, price.amount());
                if (ps.executeUpdate() != 1) {
                    return Status.NO_ACCOUNT;
                }
            }
            try (PreparedStatement ps = tx.connection().prepareStatement(
                    "SELECT COUNT(*) FROM " + claims + " WHERE owner = ?")) {
                ps.setString(1, buyer.toString());
                try (ResultSet r = ps.executeQuery()) {
                    r.next();
                    if (r.getInt(1) >= maxClaims) {
                        return Status.TOO_MUCH;
                    }
                }
            }
            try (PreparedStatement ps = tx.connection().prepareStatement("UPDATE " + claims
                    + " SET owner = ?, name = '' WHERE id = ? AND owner = ?")) {
                ps.setString(1, buyer.toString());
                ps.setLong(2, c.id());
                ps.setString(3, c.owner().toString());
                if (ps.executeUpdate() != 1) {
                    return Status.NO_ACCOUNT;
                }
            }
            try (PreparedStatement ps = tx.connection().prepareStatement(
                    "DELETE FROM " + people + " WHERE claim_id = ?")) {
                ps.setLong(1, c.id());
                ps.executeUpdate();
            }
            long cut = Money.cut(price.amount(), fee);
            Status s = Status.OK;
            if (price.amount() - cut > 0) {
                s = tx.transfer(buyer, c.owner(), Money.of(price.amount() - cut), Reason.LAND, "land:" + c.id());
            }
            if (s == Status.OK && cut > 0) {
                s = tx.withdraw(buyer, Money.of(cut), Reason.FEE, "land");
            }
            return s;
        }, s -> s == Status.OK);
    }

    // --- Plots ----------------------------------------------------------------------------------------------

    public Plot createPlot(Plot plot) throws SQLException {
        return store.transaction(tx -> {
            try (PreparedStatement ps = tx.connection().prepareStatement("INSERT INTO " + plots
                    + " (claim_id, name, world, min_x, min_y, min_z, max_x, max_y, max_z, rent, tenant, paid_until)"
                    + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, 0)", Statement.RETURN_GENERATED_KEYS)) {
                ps.setLong(1, plot.claimId());
                ps.setString(2, plot.name().length() > 64 ? plot.name().substring(0, 64) : plot.name());
                ps.setString(3, plot.world());
                ps.setInt(4, plot.minX());
                ps.setInt(5, plot.minY());
                ps.setInt(6, plot.minZ());
                ps.setInt(7, plot.maxX());
                ps.setInt(8, plot.maxY());
                ps.setInt(9, plot.maxZ());
                ps.setLong(10, plot.rent().amount());
                ps.executeUpdate();
                try (ResultSet r = ps.getGeneratedKeys()) {
                    r.next();
                    return plot.withId(r.getLong(1));
                }
            }
        }, p -> true);
    }

    /** Removes a plot nobody rents. False when someone does. */
    public boolean deletePlot(long id) throws SQLException {
        return store.transaction(tx -> {
            try (PreparedStatement ps = tx.connection().prepareStatement("DELETE FROM " + plots
                    + " WHERE id = ? AND (tenant IS NULL OR paid_until <= ?)")) {
                ps.setLong(1, id);
                ps.setLong(2, store.now());
                return ps.executeUpdate() == 1;
            }
        }, ok -> ok);
    }

    /** Plots on a server's land. */
    public List<Plot> plots(String server) throws SQLException {
        return selectPlots(" WHERE c.server = ?", ps -> ps.setString(1, server));
    }

    public List<Plot> rentedBy(UUID tenant) throws SQLException {
        return selectPlots(" WHERE p.tenant = ?", ps -> ps.setString(1, tenant.toString()));
    }

    public Plot plot(long id) throws SQLException {
        List<Plot> found = selectPlots(" WHERE p.id = ?", ps -> ps.setLong(1, id));
        return found.isEmpty() ? null : found.getFirst();
    }

    /**
     * Rents a plot, or adds days to your own rent: {@code days} of rent go to the land's owner (nowhere, on
     * server land). NO_ACCOUNT: someone else rents it, or it changed. INVALID: you own the land.
     */
    public Status rent(Plot seen, UUID tenant, int days, long now) throws SQLException {
        return store.transaction(tx -> {
            Plot p = findPlot(tx.connection(), seen.id());
            if (p == null || p.rent().amount() != seen.rent().amount() || days < 1) {
                return Status.NO_ACCOUNT;
            }
            UUID owner = ownerOf(tx.connection(), p.claimId());
            if (tenant.equals(owner)) {
                return Status.INVALID;
            }
            boolean mine = tenant.equals(p.tenant()) && p.paidUntil() > now;
            if (!mine && p.rented(now)) {
                return Status.NO_ACCOUNT;
            }
            long until = (mine ? p.paidUntil() : now) + days * 86_400_000L;
            try (PreparedStatement ps = tx.connection().prepareStatement("UPDATE " + plots
                    + " SET tenant = ?, paid_until = ? WHERE id = ? AND paid_until = ?")) {
                ps.setString(1, tenant.toString());
                ps.setLong(2, until);
                ps.setLong(3, p.id());
                ps.setLong(4, p.paidUntil());
                if (ps.executeUpdate() != 1) {
                    return Status.NO_ACCOUNT;
                }
            }
            long total = Math.multiplyExact(p.rent().amount(), days);
            if (total == 0) {
                return Status.OK;
            }
            String note = "rent:" + p.name();
            return owner == null ? tx.withdraw(tenant, Money.of(total), Reason.LAND, note)
                    : tx.transfer(tenant, owner, Money.of(total), Reason.LAND, note);
        }, s -> s == Status.OK);
    }

    /** Ends a tenancy (the tenant leaving, or it running out). No money comes back. */
    public boolean vacate(Plot seen) throws SQLException {
        return store.transaction(tx -> {
            try (PreparedStatement ps = tx.connection().prepareStatement("UPDATE " + plots
                    + " SET tenant = NULL, paid_until = 0 WHERE id = ? AND tenant = ? AND paid_until = ?")) {
                ps.setLong(1, seen.id());
                ps.setString(2, String.valueOf(seen.tenant()));
                ps.setLong(3, seen.paidUntil());
                return ps.executeUpdate() == 1;
            }
        }, ok -> ok);
    }

    /** Plots on a server whose rent ran out, emptied. */
    public List<Plot> expire(String server, long now) throws SQLException {
        List<Plot> out = new ArrayList<>();
        for (Plot p : selectPlots(" WHERE c.server = ? AND p.tenant IS NOT NULL AND p.paid_until <= ?", ps -> {
            ps.setString(1, server);
            ps.setLong(2, now);
        })) {
            if (vacate(p)) {
                out.add(p);
            }
        }
        return out;
    }

    private UUID ownerOf(Connection c, long claimId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT owner FROM " + claims + " WHERE id = ?")) {
            ps.setLong(1, claimId);
            try (ResultSet r = ps.executeQuery()) {
                String o = r.next() ? r.getString(1) : null;
                return o == null ? null : UUID.fromString(o);
            }
        }
    }

    @FunctionalInterface
    private interface Binder {
        void bind(PreparedStatement ps) throws SQLException;
    }

    private Plot findPlot(Connection c, long id) throws SQLException {
        List<Plot> found = selectPlots(c, " WHERE p.id = ?", ps -> ps.setLong(1, id));
        return found.isEmpty() ? null : found.getFirst();
    }

    private List<Plot> selectPlots(String where, Binder binder) throws SQLException {
        try (Connection c = store.connection()) {
            return selectPlots(c, where, binder);
        }
    }

    private List<Plot> selectPlots(Connection c, String where, Binder binder) throws SQLException {
        String sql = "SELECT p.id, p.claim_id, p.name, p.world, p.min_x, p.min_y, p.min_z, p.max_x, p.max_y, p.max_z,"
                + " p.rent, p.tenant, a.name, p.paid_until FROM " + plots + " p JOIN " + claims
                + " c ON c.id = p.claim_id LEFT JOIN " + accounts + " a ON a.id = p.tenant" + where + " ORDER BY p.id";
        List<Plot> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            binder.bind(ps);
            try (ResultSet r = ps.executeQuery()) {
                while (r.next()) {
                    String t = r.getString(12);
                    out.add(new Plot(r.getLong(1), r.getLong(2), r.getString(3), r.getString(4), r.getInt(5),
                            r.getInt(6), r.getInt(7), r.getInt(8), r.getInt(9), r.getInt(10), Money.of(r.getLong(11)),
                            t == null ? null : UUID.fromString(t), r.getString(13), r.getLong(14)));
                }
            }
        }
        return out;
    }

    /** For tests and the land menu: plots by land. */
    public static Map<Long, List<Plot>> byClaim(List<Plot> all) {
        Map<Long, List<Plot>> out = new HashMap<>();
        for (Plot p : all) {
            out.computeIfAbsent(p.claimId(), k -> new ArrayList<>()).add(p);
        }
        return out;
    }
}
