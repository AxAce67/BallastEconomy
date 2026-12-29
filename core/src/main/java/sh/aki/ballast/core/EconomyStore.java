package sh.aki.ballast.core;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import javax.sql.DataSource;

/**
 * Balances and the ledger, in SQLite, MySQL or PostgreSQL. The database is the only place balances live, so
 * every server sharing it sees the same money. Each change is one transaction that updates the balances and
 * writes the ledger entry together: it happens completely or not at all.
 *
 * <p>Every method blocks on the database; call them off the main thread unless the caller must have the answer
 * right away (Vault does).
 */
public final class EconomyStore {

    /** For work on many rows, where one that fails must not stop the rest. */
    public static final Logger LOG = Logger.getLogger("BallastEconomy");

    static final int SCHEMA = 1;
    private static final Pattern PREFIX = Pattern.compile("[A-Za-z0-9_]{0,32}");
    private static final int NOTE_LENGTH = 255;
    private static final int TRIES = 5;

    private final DataSource db;
    private final Dialect dialect;
    private final String accounts;
    private final String ledger;
    private final String meta;
    private final String prefix;
    private final String server;
    private final LongSupplier clock;

    /**
     * @param prefix put before every table name, so several plugins can share one database
     * @param server the name of this server, written with each ledger entry
     * @param clock milliseconds since the epoch
     */
    public EconomyStore(DataSource db, Dialect dialect, String prefix, String server, LongSupplier clock) {
        if (!PREFIX.matcher(prefix).matches()) {
            throw new IllegalArgumentException("table prefix may only use letters, digits and _: " + prefix);
        }
        this.db = db;
        this.dialect = dialect;
        this.prefix = prefix;
        this.accounts = prefix + "accounts";
        this.ledger = prefix + "ledger";
        this.meta = prefix + "meta";
        this.server = server;
        this.clock = clock;
    }

    /** Creates or updates the tables. Safe to run from several servers at once. */
    public void migrate() throws SQLException {
        try (Connection c = db.getConnection(); Statement s = c.createStatement()) {
            dialect.lockTablesUntilDone(s);
            try {
                migrate(c, s);
            } finally {
                dialect.unlockTables(s);
            }
        }
    }

    private void migrate(Connection c, Statement s) throws SQLException {
        {
            s.execute("CREATE TABLE IF NOT EXISTS " + meta + " (k VARCHAR(64) PRIMARY KEY, v VARCHAR(255) NOT NULL)");
            int version = schemaVersion(c);
            if (version > SCHEMA) {
                throw new SQLException("The database was set up by a newer Ballast Economy (schema " + version
                        + "); update the plugin.");
            }
            s.execute("CREATE TABLE IF NOT EXISTS " + accounts + " ("
                    + "id CHAR(36) PRIMARY KEY, "
                    + "name VARCHAR(32) NOT NULL, "
                    + "name_lower VARCHAR(32) NOT NULL, "
                    + "balance BIGINT NOT NULL CHECK (balance >= 0), "
                    + "created BIGINT NOT NULL, "
                    + "seen BIGINT NOT NULL"
                    + ")");
            s.execute("CREATE TABLE IF NOT EXISTS " + ledger + " ("
                    + "id " + dialect.autoId() + ", "
                    + "at BIGINT NOT NULL, "
                    + "payer CHAR(36), "
                    + "payee CHAR(36), "
                    + "amount BIGINT NOT NULL, "
                    + "reason VARCHAR(32) NOT NULL, "
                    + "server VARCHAR(64) NOT NULL, "
                    + "note VARCHAR(" + NOTE_LENGTH + ")"
                    + ")");
            dialect.createIndex(s, accounts, prefix + "accounts_name (name_lower)");
            dialect.createIndex(s, accounts, prefix + "accounts_balance (balance)");
            dialect.createIndex(s, ledger, prefix + "ledger_payer (payer, id)");
            dialect.createIndex(s, ledger, prefix + "ledger_payee (payee, id)");
            // Tuning sums the money made and destroyed over the last days; history-days deletes by age.
            dialect.createIndex(s, ledger, prefix + "ledger_at (at)");
            try (PreparedStatement p = c.prepareStatement(dialect.insertIfAbsent(meta, "k, v", "?, ?"))) {
                p.setString(1, "schema");
                p.setString(2, Integer.toString(SCHEMA));
                p.executeUpdate();
            }
            try (PreparedStatement p = c.prepareStatement("UPDATE " + meta + " SET v = ? WHERE k = ?")) {
                p.setString(1, Integer.toString(SCHEMA));
                p.setString(2, "schema");
                p.executeUpdate();
            }
        }
    }

    private int schemaVersion(Connection c) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("SELECT v FROM " + meta + " WHERE k = ?")) {
            p.setString(1, "schema");
            try (ResultSet r = p.executeQuery()) {
                return r.next() ? Integer.parseInt(r.getString(1)) : 0;
            }
        }
    }

    /**
     * The player's account, made with {@code starting} if they have none. Updates the name they are known by.
     */
    public Account open(UUID id, String name, Money starting) throws SQLException {
        return inTransaction(c -> {
            long now = clock.getAsLong();
            int created;
            try (PreparedStatement p = c.prepareStatement(dialect.insertIfAbsent(accounts,
                    "id, name, name_lower, balance, created, seen", "?, ?, ?, ?, ?, ?"))) {
                p.setString(1, id.toString());
                p.setString(2, name);
                p.setString(3, lower(name));
                p.setLong(4, starting.amount());
                p.setLong(5, now);
                p.setLong(6, now);
                created = p.executeUpdate();
            }
            if (created == 1) {
                if (starting.amount() > 0) {
                    record(c, null, id, starting, Reason.STARTING, null);
                }
            } else {
                try (PreparedStatement p = c.prepareStatement(
                        "UPDATE " + accounts + " SET name = ?, name_lower = ?, seen = ? WHERE id = ?")) {
                    p.setString(1, name);
                    p.setString(2, lower(name));
                    p.setLong(3, now);
                    p.setString(4, id.toString());
                    p.executeUpdate();
                }
            }
            return find(c, id).orElseThrow();
        }, account -> true);
    }

    public Optional<Account> account(UUID id) throws SQLException {
        try (Connection c = db.getConnection()) {
            return find(c, id);
        }
    }

    /** The account last seen with this name, ignoring case. */
    public Optional<Account> byName(String name) throws SQLException {
        try (Connection c = db.getConnection(); PreparedStatement p = c.prepareStatement(
                "SELECT id, name, balance FROM " + accounts + " WHERE name_lower = ? ORDER BY seen DESC LIMIT 1")) {
            p.setString(1, lower(name));
            try (ResultSet r = p.executeQuery()) {
                return r.next() ? Optional.of(account(r)) : Optional.empty();
            }
        }
    }

    /** A player's place among the richest (1 for the richest), or 0 without an account. */
    public int rank(UUID id) throws SQLException {
        try (Connection c = db.getConnection(); PreparedStatement p = c.prepareStatement(
                "SELECT COUNT(*) + 1, (SELECT COUNT(*) FROM " + accounts + " WHERE id = ?) FROM " + accounts
                        + " WHERE balance > (SELECT balance FROM " + accounts + " WHERE id = ?)")) {
            p.setString(1, id.toString());
            p.setString(2, id.toString());
            try (ResultSet r = p.executeQuery()) {
                return r.next() && r.getInt(2) > 0 ? r.getInt(1) : 0;
            }
        }
    }

    /** The richest players, richest first. */
    public List<Account> top(int limit) throws SQLException {
        try (Connection c = db.getConnection(); PreparedStatement p = c.prepareStatement(
                "SELECT id, name, balance FROM " + accounts + " ORDER BY balance DESC, name_lower LIMIT ?")) {
            p.setInt(1, limit);
            List<Account> list = new ArrayList<>();
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    list.add(account(r));
                }
            }
            return list;
        }
    }

    /** Money from the server to a player. */
    public Result deposit(UUID to, Money amount, Reason reason, String note) throws SQLException {
        if (amount.amount() == 0) {
            return Result.of(Status.INVALID);
        }
        return inTransaction(c -> {
            Status s = credit(c, to, amount);
            if (s != Status.OK) {
                return Result.of(s);
            }
            record(c, null, to, amount, reason, note);
            return new Result(Status.OK, balance(c, to));
        }, Result::ok);
    }

    /** Money from a player to the server. */
    public Result withdraw(UUID from, Money amount, Reason reason, String note) throws SQLException {
        if (amount.amount() == 0) {
            return Result.of(Status.INVALID);
        }
        return inTransaction(c -> {
            Status s = debit(c, from, amount);
            if (s != Status.OK) {
                return Result.of(s);
            }
            record(c, from, null, amount, reason, note);
            return new Result(Status.OK, balance(c, from));
        }, Result::ok);
    }

    /** Money from one player to another. */
    public Result transfer(UUID from, UUID to, Money amount, Reason reason, String note) throws SQLException {
        if (amount.amount() == 0 || from.equals(to)) {
            return Result.of(Status.INVALID);
        }
        return inTransaction(c -> {
            // Always touch the two rows in the same order, so two opposite payments cannot deadlock.
            Status s;
            if (from.compareTo(to) < 0) {
                s = debit(c, from, amount);
                if (s == Status.OK) {
                    s = credit(c, to, amount);
                }
            } else {
                s = credit(c, to, amount);
                if (s == Status.OK) {
                    s = debit(c, from, amount);
                }
            }
            if (s != Status.OK) {
                return Result.of(s);
            }
            record(c, from, to, amount, reason, note);
            return new Result(Status.OK, balance(c, from));
        }, Result::ok);
    }

    /** Sets a balance; the difference is recorded as money from or to the server. */
    public Result set(UUID id, Money amount, Reason reason, String note) throws SQLException {
        return inTransaction(c -> {
            Optional<Account> now = find(c, id);
            if (now.isEmpty()) {
                return Result.of(Status.NO_ACCOUNT);
            }
            long before = now.get().balance().amount();
            if (before == amount.amount()) {
                return new Result(Status.OK, amount);
            }
            try (PreparedStatement p = c.prepareStatement(
                    "UPDATE " + accounts + " SET balance = ? WHERE id = ? AND balance = ?")) {
                p.setLong(1, amount.amount());
                p.setString(2, id.toString());
                p.setLong(3, before);
                if (p.executeUpdate() != 1) {
                    throw new Conflict();
                }
            }
            if (amount.amount() > before) {
                record(c, null, id, Money.of(amount.amount() - before), reason, note);
            } else {
                record(c, id, null, Money.of(before - amount.amount()), reason, note);
            }
            return new Result(Status.OK, amount);
        }, Result::ok);
    }

    /** A player's latest ledger entries, newest first. */
    public List<LedgerEntry> history(UUID id, int limit) throws SQLException {
        try (Connection c = db.getConnection(); PreparedStatement p = c.prepareStatement(
                "SELECT id, at, payer, payee, amount, reason, server, note FROM " + ledger
                        + " WHERE payer = ? OR payee = ? ORDER BY id DESC LIMIT ?")) {
            p.setString(1, id.toString());
            p.setString(2, id.toString());
            p.setInt(3, limit);
            return entries(p);
        }
    }

    /** Ledger entries with an id above {@code id}, oldest first. Used to hear about changes on other servers. */
    public List<LedgerEntry> after(long id, int limit) throws SQLException {
        try (Connection c = db.getConnection(); PreparedStatement p = c.prepareStatement(
                "SELECT id, at, payer, payee, amount, reason, server, note FROM " + ledger
                        + " WHERE id > ? ORDER BY id LIMIT ?")) {
            p.setLong(1, id);
            p.setInt(2, limit);
            return entries(p);
        }
    }

    /** The id of the newest ledger entry, or 0. */
    public long lastId() throws SQLException {
        try (Connection c = db.getConnection(); Statement s = c.createStatement();
                ResultSet r = s.executeQuery("SELECT MAX(id) FROM " + ledger)) {
            return r.next() ? r.getLong(1) : 0;
        }
    }

    private Status debit(Connection c, UUID id, Money amount) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "UPDATE " + accounts + " SET balance = balance - ? WHERE id = ? AND balance >= ?")) {
            p.setLong(1, amount.amount());
            p.setString(2, id.toString());
            p.setLong(3, amount.amount());
            if (p.executeUpdate() == 1) {
                return Status.OK;
            }
        }
        return find(c, id).isPresent() ? Status.NOT_ENOUGH : Status.NO_ACCOUNT;
    }

    private Status credit(Connection c, UUID id, Money amount) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "UPDATE " + accounts + " SET balance = balance + ? WHERE id = ? AND balance <= ?")) {
            p.setLong(1, amount.amount());
            p.setString(2, id.toString());
            p.setLong(3, Long.MAX_VALUE - amount.amount());
            if (p.executeUpdate() == 1) {
                return Status.OK;
            }
        }
        return find(c, id).isPresent() ? Status.TOO_MUCH : Status.NO_ACCOUNT;
    }

    private Money balance(Connection c, UUID id) throws SQLException {
        return find(c, id).orElseThrow().balance();
    }

    private Optional<Account> find(Connection c, UUID id) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "SELECT id, name, balance FROM " + accounts + " WHERE id = ?")) {
            p.setString(1, id.toString());
            try (ResultSet r = p.executeQuery()) {
                return r.next() ? Optional.of(account(r)) : Optional.empty();
            }
        }
    }

    private void record(Connection c, UUID payer, UUID payee, Money amount, Reason reason, String note)
            throws SQLException {
        moved.get()[0] = true;
        try (PreparedStatement p = c.prepareStatement("INSERT INTO " + ledger
                + " (at, payer, payee, amount, reason, server, note) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            p.setLong(1, clock.getAsLong());
            setUuid(p, 2, payer);
            setUuid(p, 3, payee);
            p.setLong(4, amount.amount());
            p.setString(5, reason.name());
            p.setString(6, server);
            if (note == null) {
                p.setNull(7, Types.VARCHAR);
            } else {
                p.setString(7, note.length() > NOTE_LENGTH ? note.substring(0, NOTE_LENGTH) : note);
            }
            p.executeUpdate();
        }
    }

    private static void setUuid(PreparedStatement p, int index, UUID id) throws SQLException {
        if (id == null) {
            p.setNull(index, Types.CHAR);
        } else {
            p.setString(index, id.toString());
        }
    }

    private static List<LedgerEntry> entries(PreparedStatement p) throws SQLException {
        List<LedgerEntry> list = new ArrayList<>();
        try (ResultSet r = p.executeQuery()) {
            while (r.next()) {
                String payer = r.getString(3);
                String payee = r.getString(4);
                list.add(new LedgerEntry(r.getLong(1), r.getLong(2),
                        payer == null ? null : UUID.fromString(payer),
                        payee == null ? null : UUID.fromString(payee),
                        Money.of(r.getLong(5)), Reason.valueOf(r.getString(6)), r.getString(7), r.getString(8)));
            }
        }
        return list;
    }

    private static Account account(ResultSet r) throws SQLException {
        return new Account(UUID.fromString(r.getString(1)), r.getString(2), Money.of(r.getLong(3)));
    }

    private static String lower(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    /** Whether the transaction on this thread wrote to the ledger. */
    private final ThreadLocal<boolean[]> moved = ThreadLocal.withInitial(() -> new boolean[1]);
    private volatile Runnable afterMoney = () -> { };

    /** Runs after every committed transaction that moved money, on the thread that ran it. Keep it quick. */
    public void afterMoney(Runnable r) {
        this.afterMoney = r;
    }

    /** Runs {@code work} in a transaction, committed when {@code keep} says so, and retried if it collided. */
    private <T> T inTransaction(Work<T> work, Predicate<T> keep) throws SQLException {
        for (int attempt = 1; ; attempt++) {
            T result = null;
            boolean committed = false;
            try (Connection c = db.getConnection()) {
                c.setAutoCommit(false);
                moved.get()[0] = false;
                try {
                    result = work.run(c);
                    if (keep.test(result)) {
                        c.commit();
                        committed = true;
                        if (moved.get()[0]) {
                            afterMoney.run();
                        }
                    } else {
                        c.rollback();
                    }
                    return result;
                } catch (SQLException | RuntimeException e) {
                    if (committed) throw e;
                    c.rollback();
                    if (attempt < TRIES && retryable(e)) {
                        continue;
                    }
                    throw e;
                } finally {
                    c.setAutoCommit(true);
                }
            } catch (SQLException | RuntimeException e) {
                if (!committed) throw e;
                // The ledger and the items have already moved. A broken signal or connection
                // cleanup cannot turn this into a failed transaction or authorize a refund.
                LOG.log(java.util.logging.Level.SEVERE, "Post-commit notification or cleanup failed", e);
                return result;
            }
        }
    }

    /** Deadlocks and serialization failures (SQL state 40xxx), and a balance that changed under {@link #set}. */
    private static boolean retryable(Exception e) {
        if (e instanceof Conflict) {
            return true;
        }
        return e instanceof SQLException s && s.getSQLState() != null && s.getSQLState().startsWith("40");
    }

    /**
     * Runs other work (a job payout, a sale) in one transaction with the money it moves: both happen or neither.
     * Committed when {@code keep} says so. Retried from the start if it collided with other work.
     */
    public <T> T transaction(TxWork<T> work, Predicate<T> keep) throws SQLException {
        return inTransaction(c -> work.run(new Tx(c)), keep);
    }

    /** A connection for reads outside a transaction; close it when done. */
    public Connection connection() throws SQLException {
        return db.getConnection();
    }

    /** A table name with the configured prefix. */
    public String table(String name) {
        return prefix + name;
    }

    public Dialect dialect() {
        return dialect;
    }

    /** Milliseconds since the epoch, from the store's clock. */
    public long now() {
        return clock.getAsLong();
    }

    @FunctionalInterface
    public interface TxWork<T> {
        T run(Tx tx) throws SQLException;
    }

    /** The open transaction: its connection, and money moves recorded in the ledger like any other. */
    public final class Tx {

        private final Connection connection;

        private Tx(Connection connection) {
            this.connection = connection;
        }

        public Connection connection() {
            return connection;
        }

        public Status deposit(UUID to, Money amount, Reason reason, String note) throws SQLException {
            if (amount.amount() == 0) {
                return Status.INVALID;
            }
            Status s = credit(connection, to, amount);
            if (s == Status.OK) {
                record(connection, null, to, amount, reason, note);
            }
            return s;
        }

        public Status withdraw(UUID from, Money amount, Reason reason, String note) throws SQLException {
            if (amount.amount() == 0) {
                return Status.INVALID;
            }
            Status s = debit(connection, from, amount);
            if (s == Status.OK) {
                record(connection, from, null, amount, reason, note);
            }
            return s;
        }

        /** Moves money between players, touching the rows in a fixed order so opposite moves cannot deadlock. */
        public Status transfer(UUID from, UUID to, Money amount, Reason reason, String note) throws SQLException {
            if (amount.amount() == 0 || from.equals(to)) {
                return Status.INVALID;
            }
            Status s;
            if (from.compareTo(to) < 0) {
                s = debit(connection, from, amount);
                if (s == Status.OK) {
                    s = credit(connection, to, amount);
                }
            } else {
                s = credit(connection, to, amount);
                if (s == Status.OK) {
                    s = debit(connection, from, amount);
                }
            }
            if (s == Status.OK) {
                record(connection, from, to, amount, reason, note);
            }
            return s;
        }

        public Money balance(UUID id) throws SQLException {
            return EconomyStore.this.balance(connection, id);
        }
    }

    @FunctionalInterface
    private interface Work<T> {
        T run(Connection c) throws SQLException;
    }

    /** Thrown inside a transaction to start it again. */
    private static final class Conflict extends RuntimeException {
        Conflict() {
            super(null, null, false, false);
        }
    }
}
