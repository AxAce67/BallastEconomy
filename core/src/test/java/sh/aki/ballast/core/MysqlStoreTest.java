package sh.aki.ballast.core;

/** Runs when BALLAST_TEST_MYSQL is set. */
class MysqlStoreTest extends StoreContract {

    @Override
    DatabaseSettings settings() {
        return ServerSettings.from("BALLAST_TEST_MYSQL", Dialect.MYSQL);
    }
}
