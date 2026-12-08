package sh.aki.ballast.core;

/** The few places where SQLite, MySQL and PostgreSQL need different SQL. */
public enum Dialect {
    SQLITE("INTEGER PRIMARY KEY AUTOINCREMENT"),
    MYSQL("BIGINT AUTO_INCREMENT PRIMARY KEY"),
    POSTGRESQL("BIGSERIAL PRIMARY KEY");

    final String autoId;

    Dialect(String autoId) {
        this.autoId = autoId;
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
