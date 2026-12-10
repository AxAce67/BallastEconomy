package sh.aki.ballast.core;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/** The few places where SQLite, MySQL and PostgreSQL need different SQL. */
public enum Dialect {
    SQLITE("INTEGER PRIMARY KEY AUTOINCREMENT"),
    MYSQL("BIGINT AUTO_INCREMENT PRIMARY KEY"),
    POSTGRESQL("BIGSERIAL PRIMARY KEY");

    private final String autoId;

    Dialect(String autoId) {
        this.autoId = autoId;
    }

    /** An auto-numbered primary key column type. */
    public String autoId() {
        return autoId;
    }

    /** A column type for long text (serialized items). */
    public String longText() {
        return this == MYSQL ? "MEDIUMTEXT" : "TEXT";
    }

    /** Advisory lock id for creating tables on PostgreSQL ("ballast" in ASCII). */
    private static final long MIGRATION_LOCK = 0x62616c6c617374L;

    /**
     * Two servers starting at once on an empty database would both create the same table, and PostgreSQL's IF
     * NOT EXISTS doesn't cover that race. Call before creating tables inside a transaction: one lock for all of
     * Ballast's tables, held until the transaction ends. Nothing on other databases.
     */
    public void lockTables(Statement s) throws SQLException {
        if (this == POSTGRESQL) {
            s.execute("SELECT pg_advisory_xact_lock(" + MIGRATION_LOCK + ")");
        }
    }

    /** As {@link #lockTables}, for work outside a transaction: held until {@link #unlockTables}. */
    public void lockTablesUntilDone(Statement s) throws SQLException {
        if (this == POSTGRESQL) {
            s.execute("SELECT pg_advisory_lock(" + MIGRATION_LOCK + ")");
        }
    }

    public void unlockTables(Statement s) throws SQLException {
        if (this == POSTGRESQL) {
            s.execute("SELECT pg_advisory_unlock(" + MIGRATION_LOCK + ")");
        }
    }

    /**
     * Creates a table and its indexes if missing. Indexes are "name (columns)"; MySQL has no CREATE INDEX IF NOT
     * EXISTS, so there they go inside CREATE TABLE.
     */
    public void createTable(Statement s, String table, String columns, String... indexes)
            throws SQLException {
        lockTables(s);
        s.execute("CREATE TABLE IF NOT EXISTS " + table + " (" + columns + ")");
        for (String index : indexes) {
            createIndex(s, table, index);
        }
    }

    /**
     * Adds an index ("name (columns)") if the table doesn't have it yet, so indexes added in a later version reach
     * tables made by an earlier one. MySQL has no CREATE INDEX IF NOT EXISTS, so there it asks first.
     */
    public void createIndex(Statement s, String table, String index) throws SQLException {
        int paren = index.indexOf('(');
        String name = index.substring(0, paren).trim();
        if (this != MYSQL) {
            s.execute("CREATE INDEX IF NOT EXISTS " + name + " ON " + table + " " + index.substring(paren));
            return;
        }
        try (PreparedStatement p = s.getConnection().prepareStatement("SELECT 1 FROM information_schema.statistics"
                + " WHERE table_schema = DATABASE() AND table_name = ? AND index_name = ?")) {
            p.setString(1, table);
            p.setString(2, name);
            try (ResultSet r = p.executeQuery()) {
                if (r.next()) {
                    return;
                }
            }
        }
        s.execute("CREATE INDEX " + name + " ON " + table + " " + index.substring(paren));
    }

    /** An insert that does nothing when the primary key is already there. */
    public String insertIfAbsent(String table, String columns, String values) {
        return switch (this) {
            case SQLITE -> "INSERT OR IGNORE INTO " + table + " (" + columns + ") VALUES (" + values + ")";
            case MYSQL -> "INSERT IGNORE INTO " + table + " (" + columns + ") VALUES (" + values + ")";
            case POSTGRESQL -> "INSERT INTO " + table + " (" + columns + ") VALUES (" + values
                    + ") ON CONFLICT DO NOTHING";
        };
    }
}
