package sh.aki.ballast.core;

import java.nio.file.Path;

/**
 * Where the data is kept. SQLite uses {@code file}; MySQL and PostgreSQL use the rest.
 *
 * @param poolSize connections kept open; ignored for SQLite, which allows one writer at a time anyway
 */
public record DatabaseSettings(Dialect dialect, Path file, String host, int port, String database, String user,
        String password, int poolSize) {

    public static DatabaseSettings sqlite(Path file) {
        return new DatabaseSettings(Dialect.SQLITE, file, null, 0, null, null, null, 1);
    }
}
