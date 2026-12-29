package sh.aki.ballast.paper;

import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AccountsTest {
    @Test
    void onlyDatabaseFailureTriggersRefund() throws Exception {
        var accounts = new Accounts(null, null, Logger.getAnonymousLogger());
        try {
            var refunds = new AtomicInteger();
            accounts.submit(() -> "sold", result -> { throw new IllegalStateException("notification failed"); },
                    refunds::incrementAndGet);
            accounts.inTurn(() -> {});
            assertEquals(0, refunds.get());
            accounts.submit(() -> { throw new SQLException("rolled back"); }, result -> {}, refunds::incrementAndGet);
            accounts.inTurn(() -> {});
            assertEquals(1, refunds.get());
        } finally {
            accounts.close();
        }
    }
}
