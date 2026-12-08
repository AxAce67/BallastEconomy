package sh.aki.ballast.core;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.net.URI;

/** A database server for the tests, from an environment variable like {@code postgresql://user:pass@host:port/db}. */
final class ServerSettings {

    private ServerSettings() {
    }

    static DatabaseSettings from(String variable, Dialect dialect) {
        String value = System.getenv(variable);
        assumeTrue(value != null && !value.isBlank(), variable + " is not set");
        URI uri = URI.create(value);
        String[] user = uri.getUserInfo().split(":", 2);
        return new DatabaseSettings(dialect, null, uri.getHost(), uri.getPort(), uri.getPath().substring(1),
                user[0], user.length > 1 ? user[1] : "", 4);
    }
}
