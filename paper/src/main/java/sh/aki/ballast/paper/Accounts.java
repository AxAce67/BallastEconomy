package sh.aki.ballast.paper;

import java.sql.SQLException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import sh.aki.ballast.core.Account;
import sh.aki.ballast.core.Currency;
import sh.aki.ballast.core.EconomyStore;
import sh.aki.ballast.core.Money;

/**
 * The store, plus the balances of the players on this server kept in memory so reading them never waits on the
 * database. The database stays the truth: every change goes there first, and the copy here follows.
 */
final class Accounts {

    private final EconomyStore store;
    private final Logger log;
    private final Map<UUID, Money> online = new ConcurrentHashMap<>();
    private final ScheduledExecutorService worker;
    private volatile Currency currency;
    /** Counts changes to the copies, to notice one made while a balance is being read. */
    private long changes;

    Accounts(EconomyStore store, Currency currency, Logger log) {
        this.store = store;
        this.currency = currency;
        this.log = log;
        // One thread: each player's commands finish in the order they were typed.
        this.worker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "BallastEconomy");
            t.setDaemon(true);
            return t;
        });
    }

    EconomyStore store() {
        return store;
    }

    Currency currency() {
        return currency;
    }

    void currency(Currency currency) {
        this.currency = currency;
    }

    String format(Money money) {
        return currency.format(money);
    }

    /** Opens (or makes) the account of a player who is joining. Blocks. */
    Account join(UUID id, String name) throws SQLException {
        Account a = store.open(id, name, currency.startingBalance());
        online.put(id, a.balance());
        return a;
    }

    void quit(UUID id) {
        online.remove(id);
    }

    synchronized void remember(UUID id, Money balance) {
        changes++;
        online.computeIfPresent(id, (k, v) -> balance);
    }

    /**
     * Reads the balance again from the database. Blocks. Only the copy here depends on it, so a failure is logged and
     * never makes the work before it look failed.
     */
    void refresh(UUID id) {
        try {
            for (int i = 0; i < 5 && online.containsKey(id); i++) {
                long before;
                synchronized (this) {
                    before = changes;
                }
                Optional<Account> a = store.account(id);
                synchronized (this) {
                    // A payment that finished while we were reading knows better: read again.
                    if (changes == before) {
                        a.ifPresent(x -> online.computeIfPresent(id, (k, v) -> x.balance()));
                        return;
                    }
                }
            }
        } catch (SQLException e) {
            log.log(Level.WARNING, "Could not read a balance again", e);
        }
    }

    /** Only what is in memory: never touches the database, so safe on the main thread. */
    Optional<Money> cached(UUID id) {
        return Optional.ofNullable(online.get(id));
    }

    /** The balance; from memory for players on this server, otherwise from the database. Blocks for others. */
    Optional<Money> balance(UUID id) throws SQLException {
        Money known = online.get(id);
        return known != null ? Optional.of(known) : store.account(id).map(Account::balance);
    }

    /** Runs database work off the main thread. Failures are logged; {@code onError} tells the player. */
    void async(SqlTask task, Runnable onError) {
        Runnable work = () -> {
            try {
                task.run();
            } catch (Exception e) {
                log.log(Level.SEVERE, "Database work failed", e);
                onError.run();
            }
        };
        try {
            worker.execute(work);
        } catch (RejectedExecutionException e) {
            // The server is stopping: what is left is done right here.
            work.run();
        }
    }

    /** Runs database work after everything already waiting, and waits for it. Not on the main thread. */
    void inTurn(SqlTask task) throws Exception {
        worker.submit(() -> {
            task.run();
            return null;
        }).get(10, TimeUnit.SECONDS);
    }

    /** Database work every {@code millis} on the worker; failures are logged as "Could not {@code what}". */
    void every(long millis, String what, SqlTask task) {
        every(millis, () -> {
            try {
                task.run();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException("Could not " + what, e);
            }
        });
    }

    void every(long millis, Runnable task) {
        worker.scheduleWithFixedDelay(() -> {
            try {
                task.run();
            } catch (RuntimeException e) {
                log.log(Level.WARNING, "Background work failed", e);
            }
        }, millis, millis, TimeUnit.MILLISECONDS);
    }

    void close() {
        worker.shutdown();
        try {
            worker.awaitTermination(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @FunctionalInterface
    interface SqlTask {
        void run() throws Exception;
    }

    /** Once the database call returns, notification failures must never run the refund callback. */
    <T> void submit(java.util.concurrent.Callable<T> database, java.util.function.Consumer<T> after, Runnable refund) {
        async(() -> {
            T result = database.call();
            try {
                after.accept(result);
            } catch (RuntimeException e) {
                log.log(Level.SEVERE, "Post-transaction callback failed; the database result stands", e);
            }
        }, refund);
    }
}
