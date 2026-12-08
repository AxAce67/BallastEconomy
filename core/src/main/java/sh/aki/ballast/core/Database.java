package sh.aki.ballast.core;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

/** Opens a connection pool for the configured database. */
public final class Database {

    private Database() {
    }

    public static HikariDataSource open(DatabaseSettings s) {
        HikariConfig h = new HikariConfig();
        h.setPoolName("BallastEconomy");
        switch (s.dialect()) {
            case SQLITE -> {
                h.setJdbcUrl("jdbc:sqlite:" + s.file().toAbsolutePath());
                h.setDriverClassName("org.sqlite.JDBC");
                // One connection: SQLite has one writer at a time, and this way nothing waits on a lock.
                h.setMaximumPoolSize(1);
                h.addDataSourceProperty("journal_mode", "WAL");
                h.addDataSourceProperty("busy_timeout", "10000");
            }
            case MYSQL -> {
                h.setJdbcUrl("jdbc:mysql://" + s.host() + ":" + s.port() + "/" + s.database());
                h.setDriverClassName("com.mysql.cj.jdbc.Driver");
                h.setMaximumPoolSize(s.poolSize());
            }
            case POSTGRESQL -> {
                h.setJdbcUrl("jdbc:postgresql://" + s.host() + ":" + s.port() + "/" + s.database());
                h.setDriverClassName("org.postgresql.Driver");
                h.setMaximumPoolSize(s.poolSize());
            }
        }
        if (s.dialect() != Dialect.SQLITE) {
            h.setUsername(s.user());
            h.setPassword(s.password());
        }
        return new HikariDataSource(h);
    }
}
