package sh.aki.ballast.core;

/** Runs when BALLAST_TEST_POSTGRES is set. */
class PostgresStoreTest extends StoreContract {

    @Override
    DatabaseSettings settings() {
        return ServerSettings.from("BALLAST_TEST_POSTGRES", Dialect.POSTGRESQL);
    }
}
