package sh.aki.ballast.core.land;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import sh.aki.ballast.core.EconomyStore;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.Reason;
import sh.aki.ballast.core.Status;

/**
 * Land in the database. Buying, growing, shrinking and giving up land pay in the same transaction as the change,
 * and every change to where land is takes a lock first, so two servers (or players) cannot claim the same ground
 * at once.
 */
public final class LandStore {

    /** OK with the new claim; INVALID with the claim in the way; NOT_ENOUGH when the owner can't pay. */
    public record Result(Status status, Claim claim) {
    }

    private static final String LOCK = "land_lock";

    private final EconomyStore store;
    private final String claims;
    private final String people;
    private final String meta;
    private final String accounts;
    private final String clocks;

    public LandStore(EconomyStore store) {
        this.store = store;
        this.claims = store.table("claims");
        this.people = store.table("claim_people");
        this.meta = store.table("meta");
        this.accounts = store.table("accounts");
        this.clocks = store.table("land_clock");
    }

    public void migrate() throws SQLException {
        String p = store.table("");
        store.transaction(tx -> {
            try (Statement s = tx.connection().createStatement()) {
                store.dialect().createTable(s, claims,
                        "id " + store.dialect().autoId() + ", "
                                + "owner CHAR(36), "
                                + "server VARCHAR(64) NOT NULL, "
                                + "world VARCHAR(64) NOT NULL, "
                                + "min_x INT NOT NULL, min_z INT NOT NULL, max_x INT NOT NULL, max_z INT NOT NULL, "
                                + "name VARCHAR(64) NOT NULL, "
                                + "flags VARCHAR(255) NOT NULL, "
                                + "options VARCHAR(255) NOT NULL, "
                                + "paid_until BIGINT NOT NULL, "
                                + "created BIGINT NOT NULL",
                        p + "claims_place (server, world)",
                        p + "claims_owner (owner)");
                store.dialect().createTable(s, people,
                        "claim_id BIGINT NOT NULL, "
                                + "player CHAR(36) NOT NULL, "
                                + "role VARCHAR(16) NOT NULL, "
                                + "PRIMARY KEY (claim_id, player)");
                store.dialect().createTable(s, store.table("land_sales"),
                        "claim_id BIGINT PRIMARY KEY, "
                                + "price BIGINT NOT NULL, "
                                + "since BIGINT NOT NULL");
                store.dialect().createTable(s, clocks,
                        "server VARCHAR(64) PRIMARY KEY, "
                                + "seen BIGINT NOT NULL");
                store.dialect().createTable(s, store.table("plots"),
                        "id " + store.dialect().autoId() + ", "
                                + "claim_id BIGINT NOT NULL, "
                                + "name VARCHAR(64) NOT NULL, "
                                + "world VARCHAR(64) NOT NULL, "
                                + "min_x INT NOT NULL, min_y INT NOT NULL, min_z INT NOT NULL, "
                                + "max_x INT NOT NULL, max_y INT NOT NULL, max_z INT NOT NULL, "
                                + "rent BIGINT NOT NULL, "
                                + "tenant CHAR(36), "
                                + "paid_until BIGINT NOT NULL",
                        p + "plots_claim (claim_id)",
                        p + "plots_tenant (tenant)");
            }
            try (PreparedStatement ps = tx.connection().prepareStatement(
                    store.dialect().insertIfAbsent(meta, "k, v", "?, ?"))) {
                ps.setString(1, LOCK);
                ps.setString(2, "0");
                ps.executeUpdate();
            }
            return true;
        }, ok -> true);
    }

    /**
     * Notes that a server is running, so that time it was stopped can be told from time that passed. When it was last
     * seen {@code atLeast} or longer ago, its land tax and the rents that were running then are put off by that time:
     * players can't earn on a stopped server, nor use what they rent. Returns the time put off, or 0.
     */
    public long running(String server, long atLeast) throws SQLException {
        return store.transaction(tx -> {
            long now = store.now();
            Long seen = null;
            try (PreparedStatement ps = tx.connection().prepareStatement(
                    "SELECT seen FROM " + clocks + " WHERE server = ?")) {
                ps.setString(1, server);
                try (ResultSet r = ps.executeQuery()) {
                    if (r.next()) {
                        seen = r.getLong(1);
                    }
                }
            }
            if (seen == null) {
                try (PreparedStatement ps = tx.connection().prepareStatement(
                        store.dialect().insertIfAbsent(clocks, "server, seen", "?, ?"))) {
                    ps.setString(1, server);
                    ps.setLong(2, now);
                    ps.executeUpdate();
                }
                return 0L;
            }
            try (PreparedStatement ps = tx.connection().prepareStatement(
                    "UPDATE " + clocks + " SET seen = ? WHERE server = ? AND seen = ?")) {
                ps.setLong(1, now);
                ps.setString(2, server);
                ps.setLong(3, seen);
                if (ps.executeUpdate() != 1) {
                    return 0L;
                }
            }
            long stopped = now - seen;
            if (stopped < atLeast) {
                return 0L;
            }
            try (PreparedStatement ps = tx.connection().prepareStatement("UPDATE " + claims
                    + " SET paid_until = paid_until + ? WHERE server = ? AND owner IS NOT NULL")) {
                ps.setLong(1, stopped);
                ps.setString(2, server);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = tx.connection().prepareStatement("UPDATE " + store.table("plots")
                    + " SET paid_until = paid_until + ? WHERE tenant IS NOT NULL AND paid_until > ?"
                    + " AND claim_id IN (SELECT id FROM " + claims + " WHERE server = ?)")) {
                ps.setLong(1, stopped);
                ps.setLong(2, seen);
                ps.setString(3, server);
                ps.executeUpdate();
            }
            return stopped;
        }, x -> true);
    }

    /** All land on a server, with the owners' names and everyone's roles. */
    public List<Claim> load(String server) throws SQLException {
        try (Connection c = store.connection()) {
            return select(c, " WHERE c.server = ?", ps -> ps.setString(1, server));
        }
    }

    public Claim get(long id) throws SQLException {
        try (Connection c = store.connection()) {
            return get(c, id);
        }
    }

    /** Inside a transaction already holding {@code c}. */
    Claim get(Connection c, long id) throws SQLException {
        List<Claim> found = select(c, " WHERE c.id = ?", ps -> ps.setLong(1, id));
        return found.isEmpty() ? null : found.getFirst();
    }

    /** How many pieces of land a player owns, on every server. */
    public int count(UUID owner) throws SQLException {
        try (Connection c = store.connection(); PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM " + claims + " WHERE owner = ?")) {
            ps.setString(1, owner.toString());
            try (ResultSet r = ps.executeQuery()) {
                r.next();
                return r.getInt(1);
            }
        }
    }

    public List<Claim> owned(UUID owner) throws SQLException {
        try (Connection c = store.connection()) {
            return select(c, " WHERE c.owner = ? ORDER BY c.id", ps -> ps.setString(1, owner.toString()));
        }
    }

    /**
     * Claims new land, paying {@code price}. It must not overlap any land, nor come within {@code gap} blocks of
     * someone else's.
     */
    public Result create(Claim draft, long price, int gap) throws SQLException {
        return store.transaction(tx -> {
            lock(tx.connection());
            Claim blocking = conflict(tx.connection(), draft, draft.box(), gap);
            if (blocking != null) {
                return new Result(Status.INVALID, blocking);
            }
            if (price > 0) {
                Status s = tx.withdraw(draft.owner(), Money.of(price), Reason.LAND, "buy:" + draft.name());
                if (s != Status.OK) {
                    return new Result(s, null);
                }
            }
            try (PreparedStatement ps = tx.connection().prepareStatement("INSERT INTO " + claims
                    + " (owner, server, world, min_x, min_z, max_x, max_z, name, flags, options, paid_until, created)"
                    + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS)) {
                Box b = draft.box();
                ps.setString(1, draft.owner() == null ? null : draft.owner().toString());
                ps.setString(2, draft.server());
                ps.setString(3, b.world());
                ps.setInt(4, b.minX());
                ps.setInt(5, b.minZ());
                ps.setInt(6, b.maxX());
                ps.setInt(7, b.maxZ());
                ps.setString(8, cut(draft.name(), 64));
                ps.setString(9, encodeFlags(draft.flags()));
                ps.setString(10, encodeOptions(draft.options()));
                ps.setLong(11, draft.paidUntil());
                ps.setLong(12, store.now());
                ps.executeUpdate();
                try (ResultSet r = ps.getGeneratedKeys()) {
                    r.next();
                    return new Result(Status.OK, draft.withId(r.getLong(1)));
                }
            }
        }, r -> r.status() == Status.OK);
    }

    /**
     * Moves the edges of land, charging {@code charge} or giving back {@code refund}. The land must still be
     * where the caller saw it.
     */
    public Result resize(Claim claim, Box to, long charge, long refund, int gap) throws SQLException {
        return store.transaction(tx -> {
            lock(tx.connection());
            Claim blocking = conflict(tx.connection(), claim, to, gap);
            if (blocking != null) {
                return new Result(Status.INVALID, blocking);
            }
            Box from = claim.box();
            // Still this owner's: the land may have been sold since the dialog opened.
            try (PreparedStatement ps = tx.connection().prepareStatement("UPDATE " + claims
                    + " SET min_x = ?, min_z = ?, max_x = ?, max_z = ? WHERE id = ? AND min_x = ? AND min_z = ?"
                    + " AND max_x = ? AND max_z = ? AND " + ownerIs(claim))) {
                ps.setInt(1, to.minX());
                ps.setInt(2, to.minZ());
                ps.setInt(3, to.maxX());
                ps.setInt(4, to.maxZ());
                ps.setLong(5, claim.id());
                ps.setInt(6, from.minX());
                ps.setInt(7, from.minZ());
                ps.setInt(8, from.maxX());
                ps.setInt(9, from.maxZ());
                if (claim.owner() != null) {
                    ps.setString(10, claim.owner().toString());
                }
                if (ps.executeUpdate() != 1) {
                    return new Result(Status.NO_ACCOUNT, null);
                }
            }
            Status s = Status.OK;
            if (charge > 0) {
                s = tx.withdraw(claim.owner(), Money.of(charge), Reason.LAND, "grow:" + claim.name());
            } else if (refund > 0) {
                s = tx.deposit(claim.owner(), Money.of(refund), Reason.LAND, "shrink:" + claim.name());
            }
            return new Result(s, s == Status.OK ? claim.withBox(to) : null);
        }, r -> r.status() == Status.OK);
    }

    /** "owner = ?" for a player's land, "owner IS NULL" for the server's. */
    private static String ownerIs(Claim claim) {
        return claim.owner() == null ? "owner IS NULL" : "owner = ?";
    }

    /**
     * As {@link #delete}, when the owner asks for it: false also when the land's edges moved since the refund was
     * worked out, or someone rents a plot of it.
     */
    public boolean giveUp(Claim claim, long refund) throws SQLException {
        return delete(claim, refund, true);
    }

    /** Gives up land, giving back {@code refund}. False when it was already gone or has changed hands. */
    public boolean delete(Claim claim, long refund) throws SQLException {
        return delete(claim, refund, false);
    }

    private boolean delete(Claim claim, long refund, boolean asSeen) throws SQLException {
        return store.transaction(tx -> {
            lock(tx.connection());
            if (asSeen) {
                Claim now = get(tx.connection(), claim.id());
                if (now == null || !now.box().equals(claim.box()) || rented(tx.connection(), claim.id())) {
                    return false;
                }
            }
            try (PreparedStatement ps = tx.connection().prepareStatement(
                    "DELETE FROM " + claims + " WHERE id = ? AND " + ownerIs(claim))) {
                ps.setLong(1, claim.id());
                if (claim.owner() != null) {
                    ps.setString(2, claim.owner().toString());
                }
                if (ps.executeUpdate() != 1) {
                    return false;
                }
            }
            for (String t : new String[] {people, store.table("land_sales"), store.table("plots")}) {
                try (PreparedStatement ps = tx.connection().prepareStatement(
                        "DELETE FROM " + t + " WHERE claim_id = ?")) {
                    ps.setLong(1, claim.id());
                    ps.executeUpdate();
                }
            }
            if (refund > 0 && claim.owner() != null) {
                Status s = tx.deposit(claim.owner(), Money.of(refund), Reason.LAND, "sell:" + claim.name());
                if (s != Status.OK) {
                    throw new SQLException("Could not refund land " + claim.id() + ": " + s);
                }
            }
            return true;
        }, ok -> ok);
    }

    private boolean rented(Connection c, long claimId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM " + store.table("plots")
                + " WHERE claim_id = ? AND tenant IS NOT NULL AND paid_until > ?")) {
            ps.setLong(1, claimId);
            ps.setLong(2, store.now());
            try (ResultSet r = ps.executeQuery()) {
                r.next();
                return r.getInt(1) > 0;
            }
        }
    }

    /** Saves the name, flags and options. */
    public void saveSettings(Claim claim) throws SQLException {
        store.transaction(tx -> {
            try (PreparedStatement ps = tx.connection().prepareStatement("UPDATE " + claims
                    + " SET name = ?, flags = ?, options = ? WHERE id = ?")) {
                ps.setString(1, cut(claim.name(), 64));
                ps.setString(2, encodeFlags(claim.flags()));
                ps.setString(3, encodeOptions(claim.options()));
                ps.setLong(4, claim.id());
                return ps.executeUpdate();
            }
        }, n -> true);
    }

    /** Gives a player a role on land; VISITOR takes their role away. */
    public void setRole(long claimId, UUID player, Role role) throws SQLException {
        if (role == Role.OWNER) {
            throw new IllegalArgumentException("ownership is not a role to hand out");
        }
        store.transaction(tx -> {
            try (PreparedStatement ps = tx.connection().prepareStatement(
                    "DELETE FROM " + people + " WHERE claim_id = ? AND player = ?")) {
                ps.setLong(1, claimId);
                ps.setString(2, player.toString());
                ps.executeUpdate();
            }
            if (role != Role.VISITOR) {
                try (PreparedStatement ps = tx.connection().prepareStatement(
                        "INSERT INTO " + people + " (claim_id, player, role) VALUES (?, ?, ?)")) {
                    ps.setLong(1, claimId);
                    ps.setString(2, player.toString());
                    ps.setString(3, role.name());
                    ps.executeUpdate();
                }
            }
            return true;
        }, ok -> true);
    }

    /**
     * Pays tax: takes {@code amount} from the owner and moves the paid-until time from what the caller saw to
     * {@code until}. NO_ACCOUNT when someone else changed it first.
     */
    public Status payTax(Claim claim, long amount, long until) throws SQLException {
        return store.transaction(tx -> {
            try (PreparedStatement ps = tx.connection().prepareStatement("UPDATE " + claims
                    + " SET paid_until = ? WHERE id = ? AND paid_until = ?")) {
                ps.setLong(1, until);
                ps.setLong(2, claim.id());
                ps.setLong(3, claim.paidUntil());
                if (ps.executeUpdate() != 1) {
                    return Status.NO_ACCOUNT;
                }
            }
            return amount > 0 ? tx.withdraw(claim.owner(), Money.of(amount), Reason.LAND, "tax:" + claim.name())
                    : Status.OK;
        }, s -> s == Status.OK);
    }

    // --- Inside ---------------------------------------------------------------------------------------------

    /** Every change to where land is goes one at a time, on every server, by updating the same row first. */
    private void lock(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE " + meta + " SET v = v WHERE k = ?")) {
            ps.setString(1, LOCK);
            ps.executeUpdate();
        }
    }

    /** Land in the way of {@code claim} taking up {@code box}: overlapping it, or too close if not the same owner's. */
    private Claim conflict(Connection c, Claim claim, Box box, int gap) throws SQLException {
        List<Claim> near = select(c, " WHERE c.server = ? AND c.world = ? AND c.min_x <= ? AND c.max_x >= ?"
                + " AND c.min_z <= ? AND c.max_z >= ?", ps -> {
                    ps.setString(1, claim.server());
                    ps.setString(2, box.world());
                    ps.setInt(3, box.maxX() + gap);
                    ps.setInt(4, box.minX() - gap);
                    ps.setInt(5, box.maxZ() + gap);
                    ps.setInt(6, box.minZ() - gap);
                });
        for (Claim other : near) {
            if (other.id() == claim.id()) {
                continue;
            }
            boolean mine = claim.owner() != null && claim.owner().equals(other.owner());
            int need = mine || claim.serverRun() ? 0 : gap;
            if (other.box().near(box, need)) {
                return other;
            }
        }
        return null;
    }

    @FunctionalInterface
    private interface Binder {
        void bind(PreparedStatement ps) throws SQLException;
    }

    private List<Claim> select(Connection c, String where, Binder binder) throws SQLException {
        String sql = "SELECT c.id, c.owner, a.name, c.name, c.server, c.world, c.min_x, c.min_z, c.max_x, c.max_z,"
                + " c.flags, c.options, c.paid_until, c.created FROM " + claims + " c LEFT JOIN " + accounts
                + " a ON a.id = c.owner" + where;
        Map<Long, Claim> found = new LinkedHashMap<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            binder.bind(ps);
            try (ResultSet r = ps.executeQuery()) {
                while (r.next()) {
                    String owner = r.getString(2);
                    found.put(r.getLong(1), new Claim(r.getLong(1), owner == null ? null : UUID.fromString(owner),
                            r.getString(3), r.getString(4), r.getString(5),
                            new Box(r.getString(6), r.getInt(7), r.getInt(8), r.getInt(9), r.getInt(10)),
                            decodeFlags(r.getString(11)), decodeOptions(r.getString(12)), Map.of(), r.getLong(13),
                            r.getLong(14)));
                }
            }
        }
        if (found.isEmpty()) {
            return List.of();
        }
        Map<Long, Map<UUID, Role>> roles = new HashMap<>();
        StringBuilder in = new StringBuilder();
        for (int i = 0; i < found.size(); i++) {
            in.append(i == 0 ? "?" : ", ?");
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT claim_id, player, role FROM " + people
                + " WHERE claim_id IN (" + in + ")")) {
            int i = 1;
            for (long id : found.keySet()) {
                ps.setLong(i++, id);
            }
            try (ResultSet r = ps.executeQuery()) {
                while (r.next()) {
                    roles.computeIfAbsent(r.getLong(1), k -> new HashMap<>())
                            .put(UUID.fromString(r.getString(2)), Role.valueOf(r.getString(3)));
                }
            }
        }
        List<Claim> out = new ArrayList<>();
        for (Claim cl : found.values()) {
            Map<UUID, Role> p = roles.get(cl.id());
            out.add(p == null ? cl : new Claim(cl.id(), cl.owner(), cl.ownerName(), cl.name(), cl.server(), cl.box(),
                    cl.flags(), cl.options(), p, cl.paidUntil(), cl.created()));
        }
        return out;
    }

    /** "MEMBER=BUILD,DOORS;VISITOR=ENTER". */
    static String encodeFlags(Map<Role, Set<Flag>> flags) {
        StringBuilder s = new StringBuilder();
        for (Role r : new Role[] {Role.MEMBER, Role.VISITOR}) {
            if (!s.isEmpty()) {
                s.append(';');
            }
            s.append(r.name()).append('=');
            List<String> names = new ArrayList<>();
            for (Flag f : flags.getOrDefault(r, Set.of())) {
                names.add(f.name());
            }
            s.append(String.join(",", names));
        }
        return s.toString();
    }

    static Map<Role, Set<Flag>> decodeFlags(String text) {
        Map<Role, Set<Flag>> out = new EnumMap<>(Role.class);
        for (String part : text.split(";")) {
            int eq = part.indexOf('=');
            if (eq < 0) {
                continue;
            }
            Set<Flag> set = EnumSet.noneOf(Flag.class);
            for (String f : part.substring(eq + 1).split(",")) {
                if (!f.isBlank()) {
                    try {
                        set.add(Flag.valueOf(f.trim().toUpperCase(Locale.ROOT)));
                    } catch (IllegalArgumentException e) {
                        // A flag from a newer version: ignore it.
                    }
                }
            }
            try {
                out.put(Role.valueOf(part.substring(0, eq).trim()), set);
            } catch (IllegalArgumentException e) {
                // Unknown role: ignore it.
            }
        }
        return out;
    }

    static String encodeOptions(Set<Option> options) {
        List<String> names = new ArrayList<>();
        for (Option o : options) {
            names.add(o.name());
        }
        return String.join(",", names);
    }

    static Set<Option> decodeOptions(String text) {
        Set<Option> out = EnumSet.noneOf(Option.class);
        for (String o : text.split(",")) {
            if (!o.isBlank()) {
                try {
                    out.add(Option.valueOf(o.trim()));
                } catch (IllegalArgumentException e) {
                    // From a newer version: ignore it.
                }
            }
        }
        return out;
    }

    private static String cut(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }
}
