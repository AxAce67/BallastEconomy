package sh.aki.ballast.core;

import java.nio.file.Path;
import org.junit.jupiter.api.io.TempDir;

class SqliteStoreTest extends StoreContract {

    @TempDir
    Path dir;

    @Override
    DatabaseSettings settings() {
        return DatabaseSettings.sqlite(dir.resolve("economy.db"));
    }
}
