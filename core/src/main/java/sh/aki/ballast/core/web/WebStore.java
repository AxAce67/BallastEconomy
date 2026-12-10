package sh.aki.ballast.core.web;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import sh.aki.ballast.core.EconomyStore;

/**
 * Signing in to the web pages. A player asks in game and gets a link with a one-time token; opening it trades the
 * token for a session. Only hashes of tokens and sessions are kept, so reading the database doesn't let anyone in.
 * Any server can hand out links while another serves the pages.
 */
public final class WebStore {

    /**
     * Who is signed in, and what they were allowed when they asked for the link: admin pages, and the market
     * (buying and listing). Rights are fixed then, because the player may not be online later to ask.
     */
    public record Session(UUID player, boolean admin, boolean market, long expires) {

        int rights() {
            return (admin ? 1 : 0) | (market ? 2 : 0);
        }

        static Session of(String player, int rights, long expires) {
            return new Session(UUID.fromString(player), (rights & 1) != 0, (rights & 2) != 0, expires);
        }
    }

    private static final SecureRandom RANDOM = new SecureRandom();

    private final EconomyStore store;
    private final String tokens;
    private final String sessions;

    public WebStore(EconomyStore store) {
        this.store = store;
        this.tokens = store.table("web_tokens");
        this.sessions = store.table("web_sessions");
    }

    public void migrate() throws SQLException {
        store.transaction(tx -> {
            try (Statement s = tx.connection().createStatement()) {
                for (String t : new String[] {tokens, sessions}) {
                    store.dialect().createTable(s, t,
                            "hash CHAR(64) PRIMARY KEY, "
                                    + "player CHAR(36) NOT NULL, "
                                    + "rights INT NOT NULL, "
                                    + "expires BIGINT NOT NULL");
                }
            }
            return true;
        }, ok -> true);
    }

    /** A new one-time sign-in token, good for {@code ttl} milliseconds. */
    public String issue(UUID player, boolean admin, long ttl) throws SQLException {
        return issue(player, admin, false, ttl);
    }

    /** A new one-time sign-in token with the player's rights as they are now. */
    public String issue(UUID player, boolean admin, boolean market, long ttl) throws SQLException {
        String raw = random();
        insert(tokens, raw, new Session(player, admin, market, store.now() + ttl));
        return raw;
    }

    /** Uses up a token and starts a session for {@code ttl} milliseconds; null if the token is unknown or old. */
    public String redeem(String token, long ttl) throws SQLException {
        return redeem(token, ttl, ttl);
    }

    /**
     * As {@link #redeem(String, long)}, with admin sessions lasting {@code adminTtl}: whether someone is an admin
     * is known only when they ask for the link, so a shorter session stops it outlasting their rights for long.
     */
    public String redeem(String token, long ttl, long adminTtl) throws SQLException {
        if (token == null || token.length() > 100) {
            return null;
        }
        String hash = hash(token);
        long now = store.now();
        Session s = store.transaction(tx -> {
            Session found = null;
            try (PreparedStatement ps = tx.connection().prepareStatement(
                    "SELECT player, rights, expires FROM " + tokens + " WHERE hash = ?")) {
                ps.setString(1, hash);
                try (ResultSet r = ps.executeQuery()) {
                    if (r.next()) {
                        found = Session.of(r.getString(1), r.getInt(2), r.getLong(3));
                    }
                }
            }
            try (PreparedStatement ps = tx.connection().prepareStatement("DELETE FROM " + tokens + " WHERE hash = ?")) {
                ps.setString(1, hash);
                // Deleting is what makes it one-time: of two people racing with the same token, one deletes it.
                if (ps.executeUpdate() != 1) {
                    return null;
                }
            }
            return found != null && found.expires() > now ? found : null;
        }, x -> true);
        if (s == null) {
            return null;
        }
        String raw = random();
        insert(sessions, raw, new Session(s.player(), s.admin(), s.market(), now + (s.admin() ? adminTtl : ttl)));
        return raw;
    }

    /** Who a token would sign in, without using it up; null if unknown or old. */
    public Session peek(String token) throws SQLException {
        if (token == null || token.length() > 100) {
            return null;
        }
        try (Connection c = store.connection(); PreparedStatement ps = c.prepareStatement(
                "SELECT player, rights, expires FROM " + tokens + " WHERE hash = ? AND expires > ?")) {
            ps.setString(1, hash(token));
            ps.setLong(2, store.now());
            try (ResultSet r = ps.executeQuery()) {
                return r.next() ? Session.of(r.getString(1), r.getInt(2), r.getLong(3)) : null;
            }
        }
    }

    /** The session for a cookie, or null. */
    public Session session(String raw) throws SQLException {
        if (raw == null || raw.length() > 100) {
            return null;
        }
        try (Connection c = store.connection(); PreparedStatement ps = c.prepareStatement(
                "SELECT player, rights, expires FROM " + sessions + " WHERE hash = ? AND expires > ?")) {
            ps.setString(1, hash(raw));
            ps.setLong(2, store.now());
            try (ResultSet r = ps.executeQuery()) {
                return r.next() ? Session.of(r.getString(1), r.getInt(2), r.getLong(3)) : null;
            }
        }
    }

    public void end(String raw) throws SQLException {
        if (raw == null) {
            return;
        }
        store.transaction(tx -> {
            try (PreparedStatement ps = tx.connection().prepareStatement("DELETE FROM " + sessions + " WHERE hash = ?")) {
                ps.setString(1, hash(raw));
                return ps.executeUpdate();
            }
        }, n -> true);
    }

    /** Signs a player out everywhere. */
    public int endAll(UUID player) throws SQLException {
        return store.transaction(tx -> {
            try (PreparedStatement ps = tx.connection().prepareStatement(
                    "DELETE FROM " + sessions + " WHERE player = ?")) {
                ps.setString(1, player.toString());
                return ps.executeUpdate();
            }
        }, n -> true);
    }

    /** Clears out what has run out. */
    public void forget() throws SQLException {
        long now = store.now();
        store.transaction(tx -> {
            for (String t : new String[] {tokens, sessions}) {
                try (PreparedStatement ps = tx.connection().prepareStatement(
                        "DELETE FROM " + t + " WHERE expires <= ?")) {
                    ps.setLong(1, now);
                    ps.executeUpdate();
                }
            }
            return true;
        }, ok -> true);
    }

    private void insert(String table, String raw, Session s) throws SQLException {
        store.transaction(tx -> {
            try (PreparedStatement ps = tx.connection().prepareStatement("INSERT INTO " + table
                    + " (hash, player, rights, expires) VALUES (?, ?, ?, ?)")) {
                ps.setString(1, hash(raw));
                ps.setString(2, s.player().toString());
                ps.setInt(3, s.rights());
                ps.setLong(4, s.expires());
                return ps.executeUpdate();
            }
        }, n -> true);
    }

    private static String random() {
        byte[] b = new byte[32];
        RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    static String hash(String raw) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
