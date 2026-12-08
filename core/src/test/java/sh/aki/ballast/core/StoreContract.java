package sh.aki.ballast.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The same tests against each database. */
abstract class StoreContract {

    private static final Money START = Money.of(1000);

    private final AtomicLong clock = new AtomicLong(1_000);
    private final String prefix = "t" + Long.toHexString(new Random().nextLong() & 0xffffffffL) + "_";
    private HikariDataSource db;
    private EconomyStore store;
    private final UUID alice = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private final UUID bob = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    abstract DatabaseSettings settings() throws Exception;

    @BeforeEach
    void open() throws Exception {
        DatabaseSettings settings = settings();
        db = Database.open(settings);
        store = new EconomyStore(db, settings.dialect(), prefix, "test", clock::incrementAndGet);
        store.migrate();
    }

    @AfterEach
    void drop() throws Exception {
        if (db == null) {
            return;
        }
        try (Connection c = db.getConnection(); Statement s = c.createStatement()) {
            for (String t : List.of("accounts", "ledger", "meta", "job_members", "job_stats", "listings", "mail", "shops", "auctions", "orders")) {
                s.execute("DROP TABLE IF EXISTS " + prefix + t);
            }
        }
        db.close();
    }

    @Test
    void jobPayoutsPayAndSaveProgressTogether() throws Exception {
        sh.aki.ballast.core.jobs.JobStore jobs = new sh.aki.ballast.core.jobs.JobStore(store,
                java.time.ZoneOffset.UTC);
        jobs.migrate();
        jobs.migrate();
        store.open(alice, "Alice", START);
        jobs.save(alice, new sh.aki.ballast.core.jobs.Membership("miner", 1, 0, true));

        jobs.pay(List.of(new sh.aki.ballast.core.jobs.Payout(alice, "miner", Money.of(25), 50, 3, 2, 40)));
        jobs.pay(List.of(new sh.aki.ballast.core.jobs.Payout(alice, "miner", Money.ZERO, 1, 1, 2, 41)));

        assertEquals(Money.of(1025), store.account(alice).orElseThrow().balance());
        LedgerEntry e = store.history(alice, 1).getFirst();
        assertEquals(Reason.JOB, e.reason());
        assertEquals("miner", e.note());
        sh.aki.ballast.core.jobs.Membership m = jobs.load(alice).get("miner");
        assertEquals(2, m.level());
        assertEquals(41, m.xp(), 1e-9);
        sh.aki.ballast.core.jobs.JobStats s = jobs.stats(7).getFirst();
        assertEquals(25, s.money());
        assertEquals(51, s.points(), 1e-9);
        assertEquals(4, s.minutes());

        m.active(false);
        jobs.save(alice, m);
        assertTrue(!jobs.load(alice).get("miner").active());
        assertEquals(alice, jobs.top("miner", 5).getFirst().getKey());
    }

    @Test
    void marketSalesMoveMoneyAndTheItemTogether() throws Exception {
        sh.aki.ballast.core.market.MarketStore market = new sh.aki.ballast.core.market.MarketStore(store);
        market.migrate();
        market.migrate();
        store.open(alice, "Alice", START);
        store.open(bob, "Bob", START);

        var listed = market.list(alice, "ITEMDATA", "diamond", "Diamond", 4, Money.of(400), Money.of(4),
                clock.get() + 100_000, "test");
        assertEquals(Status.OK, listed.status());
        assertEquals(Money.of(996), store.account(alice).orElseThrow().balance());
        assertEquals(1, market.count(alice));
        assertEquals("Alice", market.browse(null, null, sh.aki.ballast.core.market.MarketStore.Sort.NEWEST, 0, 10)
                .getFirst().sellerName());
        assertEquals(1, market.browse("diamond", null, sh.aki.ballast.core.market.MarketStore.Sort.CHEAPEST, 0, 10)
                .size());
        assertEquals(1, market.browse(null, "DIAM", sh.aki.ballast.core.market.MarketStore.Sort.NEWEST, 0, 10).size());

        assertEquals(Status.INVALID, market.buy(listed.id(), alice, 0.05).status());
        assertEquals(Status.OK, market.buy(listed.id(), bob, 0.05).status());
        assertEquals(Status.NO_ACCOUNT, market.buy(listed.id(), bob, 0.05).status());
        // 400 from Bob: 380 to Alice, 20 kept as the fee.
        assertEquals(Money.of(600), store.account(bob).orElseThrow().balance());
        assertEquals(Money.of(1376), store.account(alice).orElseThrow().balance());
        assertEquals(100.0, market.recentUnitPrice("diamond", 10), 1e-9);

        var mail = market.mail(bob, 10);
        assertEquals(1, mail.size());
        assertEquals("ITEMDATA", mail.getFirst().item());
        assertTrue(market.claim(mail.getFirst().id(), bob));
        assertTrue(!market.claim(mail.getFirst().id(), bob));
        assertEquals(0, market.mailCount(bob));
    }

    @Test
    void unsoldListingsGoBackToTheSeller() throws Exception {
        sh.aki.ballast.core.market.MarketStore market = new sh.aki.ballast.core.market.MarketStore(store);
        market.migrate();
        store.open(alice, "Alice", START);
        store.open(bob, "Bob", Money.of(10));
        long a = market.list(alice, "A", "stone", "Stone", 1, Money.of(5), Money.ZERO, clock.get() + 1_000_000, "t")
                .id();
        long b = market.list(alice, "B", "dirt", "Dirt", 1, Money.of(5), Money.ZERO, clock.get() + 5, "t").id();
        long c = market.list(alice, "C", "sand", "Sand", 1, Money.of(50), Money.ZERO, clock.get() + 1_000_000, "t")
                .id();

        assertEquals(Status.NOT_ENOUGH, market.buy(c, bob, 0).status());
        assertEquals(1, market.browse("sand", null, sh.aki.ballast.core.market.MarketStore.Sort.NEWEST, 0, 10).size());
        assertTrue(market.cancel(a, alice));
        assertTrue(!market.cancel(a, alice));
        clock.addAndGet(100);
        assertEquals(List.of(b), market.expire(10).stream().map(sh.aki.ballast.core.market.Listing::id).toList());
        assertTrue(market.expire(10).isEmpty());
        assertEquals(Status.NO_ACCOUNT, market.buy(b, bob, 0).status());
        assertEquals(List.of("A", "B"), market.mail(alice, 10).stream().map(sh.aki.ballast.core.market.Mail::item)
                .toList());
    }

    @Test
    void onlyOneBuyerGetsAListing() throws Exception {
        sh.aki.ballast.core.market.MarketStore market = new sh.aki.ballast.core.market.MarketStore(store);
        market.migrate();
        store.open(alice, "Alice", START);
        List<UUID> buyers = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            UUID id = UUID.randomUUID();
            buyers.add(id);
            store.open(id, "b" + i, START);
        }
        long id = market.list(alice, "X", "diamond", "Diamond", 1, Money.of(100), Money.ZERO,
                clock.get() + 1_000_000, "t").id();
        ExecutorService pool = Executors.newFixedThreadPool(6);
        List<Future<Status>> tries = new ArrayList<>();
        for (UUID b : buyers) {
            tries.add(pool.submit(() -> market.buy(id, b, 0).status()));
        }
        int won = 0;
        for (Future<Status> f : tries) {
            if (f.get() == Status.OK) {
                won++;
            }
        }
        pool.shutdown();
        assertEquals(1, won);
        long total = 0;
        for (UUID b : buyers) {
            total += store.account(b).orElseThrow().balance().amount();
        }
        assertEquals(6 * 1000 - 100, total);
        assertEquals(Money.of(1100), store.account(alice).orElseThrow().balance());
    }

    @Test
    void auctionsHoldBidsAndPayTheSellerAtTheEnd() throws Exception {
        sh.aki.ballast.core.market.MarketStore market = new sh.aki.ballast.core.market.MarketStore(store);
        market.migrate();
        sh.aki.ballast.core.market.AuctionStore auctions = new sh.aki.ballast.core.market.AuctionStore(store, market);
        auctions.migrate();
        auctions.migrate();
        UUID carol = UUID.fromString("00000000-0000-0000-0000-00000000000c");
        store.open(alice, "Alice", START);
        store.open(bob, "Bob", START);
        store.open(carol, "Carol", START);
        long id = auctions.start(alice, "X", "diamond", "Diamond", 2, Money.of(100), clock.get() + 1_000, "t");

        assertEquals(Status.TOO_MUCH, auctions.bid(id, bob, Money.of(99), 0.05, 0).status());
        assertEquals(Status.INVALID, auctions.bid(id, alice, Money.of(500), 0.05, 0).status());
        assertEquals(Status.OK, auctions.bid(id, bob, Money.of(100), 0.05, 0).status());
        assertEquals(Money.of(900), store.account(bob).orElseThrow().balance());
        assertEquals(Status.INVALID, auctions.bid(id, bob, Money.of(200), 0.05, 0).status());
        var low = auctions.bid(id, carol, Money.of(104), 0.05, 0);
        assertEquals(Status.TOO_MUCH, low.status());
        assertEquals(105, low.minimum());
        assertEquals(Status.NOT_ENOUGH, auctions.bid(id, carol, Money.of(5000), 0.05, 0).status());
        assertEquals(Status.OK, auctions.bid(id, carol, Money.of(300), 0.05, 0).status());
        assertEquals(Money.of(1000), store.account(bob).orElseThrow().balance());
        assertEquals(Money.of(700), store.account(carol).orElseThrow().balance());
        assertEquals("Carol", auctions.get(id).bidderName());
        assertEquals(1, auctions.mine(carol).size());
        assertEquals(0, auctions.mine(bob).size());
        assertEquals(false, auctions.cancel(id, alice));

        // A bid near the end pushes it back.
        long end = auctions.get(id).ends();
        clock.set(end - 10);
        assertEquals(Status.OK, auctions.bid(id, bob, Money.of(400), 0.05, 500).status());
        assertTrue(auctions.get(id).ends() > end);
        assertEquals(List.of(), auctions.settle(0.1, 10));

        clock.addAndGet(10_000);
        assertEquals(List.of(), auctions.open(0, 10));
        var ended = auctions.settle(0.1, 10);
        assertEquals(1, ended.size());
        assertEquals("SOLD", ended.getFirst().status());
        assertEquals(List.of(), auctions.settle(0.1, 10));
        assertEquals(Money.of(1360), store.account(alice).orElseThrow().balance());
        assertEquals(Money.of(600), store.account(bob).orElseThrow().balance());
        assertEquals(Money.of(1000), store.account(carol).orElseThrow().balance());
        assertEquals(1, market.mailCount(bob));

        // No bids: the item goes back; and an auction can be cancelled before anyone bids.
        long quiet = auctions.start(alice, "Y", "dirt", "Dirt", 1, Money.of(5), clock.get() + 100, "t");
        long gone = auctions.start(alice, "Z", "sand", "Sand", 1, Money.of(5), clock.get() + 100_000, "t");
        assertTrue(auctions.cancel(gone, alice));
        clock.addAndGet(1_000);
        assertEquals("UNSOLD", auctions.settle(0.1, 10).getFirst().status());
        assertEquals(2, market.mailCount(alice));
        assertEquals(quiet, auctions.get(quiet).id());
    }

    @Test
    void onlyOneOfTwoEqualBidsWins() throws Exception {
        sh.aki.ballast.core.market.MarketStore market = new sh.aki.ballast.core.market.MarketStore(store);
        market.migrate();
        sh.aki.ballast.core.market.AuctionStore auctions = new sh.aki.ballast.core.market.AuctionStore(store, market);
        auctions.migrate();
        store.open(alice, "Alice", START);
        List<UUID> bidders = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            UUID id = UUID.randomUUID();
            bidders.add(id);
            store.open(id, "b" + i, START);
        }
        long id = auctions.start(alice, "X", "diamond", "Diamond", 1, Money.of(100), clock.get() + 1_000_000, "t");
        ExecutorService pool = Executors.newFixedThreadPool(6);
        List<Future<Status>> tries = new ArrayList<>();
        for (UUID b : bidders) {
            tries.add(pool.submit(() -> auctions.bid(id, b, Money.of(100), 0.05, 0).status()));
        }
        int won = 0;
        for (Future<Status> f : tries) {
            if (f.get() == Status.OK) {
                won++;
            }
        }
        pool.shutdown();
        assertEquals(1, won);
        long total = 0;
        for (UUID b : bidders) {
            total += store.account(b).orElseThrow().balance().amount();
        }
        assertEquals(6 * 1000 - 100, total);
    }

    @Test
    void buyOrdersHoldMoneyAndPaySellers() throws Exception {
        sh.aki.ballast.core.market.MarketStore market = new sh.aki.ballast.core.market.MarketStore(store);
        market.migrate();
        sh.aki.ballast.core.market.OrderStore orders = new sh.aki.ballast.core.market.OrderStore(store, market);
        orders.migrate();
        orders.migrate();
        store.open(alice, "Alice", START);
        store.open(bob, "Bob", START);
        assertEquals(Status.NOT_ENOUGH, orders.place(alice, "C", "coal", "Coal", 200, Money.of(10), clock.get()
                + 1_000_000, "t").status());
        long id = orders.place(alice, "C", "coal", "Coal", 64, Money.of(10), clock.get() + 1_000_000, "t").id();
        assertEquals(Money.of(360), store.account(alice).orElseThrow().balance());
        assertEquals(1, orders.open("coal", 0, 10).size());

        assertEquals(Status.INVALID, orders.fill(id, alice, 1, List.of("C"), 0).status());
        assertEquals(Status.TOO_MUCH, orders.fill(id, bob, 65, List.of("C"), 0).status());
        assertEquals(Status.OK, orders.fill(id, bob, 40, List.of("C40"), 0.1).status());
        assertEquals(Money.of(1360), store.account(bob).orElseThrow().balance());
        assertEquals(24, orders.get(id).remaining());
        assertEquals(1, market.mailCount(alice));

        // Cancelling gives back the money for the 24 not filled.
        assertTrue(orders.cancel(id, alice));
        assertEquals(Money.of(600), store.account(alice).orElseThrow().balance());
        assertEquals(Status.NO_ACCOUNT, orders.fill(id, bob, 1, List.of("C"), 0).status());

        // Filling all of it closes it; an order that runs out gives the rest back.
        long all = orders.place(alice, "D", "dirt", "Dirt", 10, Money.of(1), clock.get() + 1_000_000, "t").id();
        assertEquals(Status.OK, orders.fill(all, bob, 10, List.of("D"), 0).status());
        assertEquals("FILLED", orders.get(all).status());
        long late = orders.place(alice, "S", "sand", "Sand", 10, Money.of(5), clock.get() + 100, "t").id();
        assertEquals(Money.of(540), store.account(alice).orElseThrow().balance());
        clock.addAndGet(1_000);
        assertEquals(1, orders.expire(10).size());
        assertEquals("EXPIRED", orders.get(late).status());
        assertEquals(Money.of(590), store.account(alice).orElseThrow().balance());
        assertEquals(List.of(), orders.mine(alice));
    }

    @Test
    void twoSellersCannotFillTheSamePart() throws Exception {
        sh.aki.ballast.core.market.MarketStore market = new sh.aki.ballast.core.market.MarketStore(store);
        market.migrate();
        sh.aki.ballast.core.market.OrderStore orders = new sh.aki.ballast.core.market.OrderStore(store, market);
        orders.migrate();
        store.open(alice, "Alice", START);
        long id = orders.place(alice, "C", "coal", "Coal", 10, Money.of(10), clock.get() + 1_000_000, "t").id();
        List<UUID> sellers = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            UUID s = UUID.randomUUID();
            sellers.add(s);
            store.open(s, "s" + i, START);
        }
        ExecutorService pool = Executors.newFixedThreadPool(6);
        List<Future<Status>> tries = new ArrayList<>();
        for (UUID s : sellers) {
            tries.add(pool.submit(() -> orders.fill(id, s, 4, List.of("C"), 0).status()));
        }
        int filled = 0;
        for (Future<Status> f : tries) {
            if (f.get() == Status.OK) {
                filled++;
            }
        }
        pool.shutdown();
        assertTrue(filled <= 2);
        assertEquals(10 - 4 * filled, orders.get(id).remaining());
        long paid = 0;
        for (UUID s : sellers) {
            paid += store.account(s).orElseThrow().balance().amount() - 1000;
        }
        assertEquals(40L * filled, paid);
    }

    @Test
    void shopsPayTheRightWayRound() throws Exception {
        sh.aki.ballast.core.shop.ShopStore shops = new sh.aki.ballast.core.shop.ShopStore(store);
        shops.migrate();
        shops.migrate();
        store.open(alice, "Alice", START);
        store.open(bob, "Bob", START);
        long sell = shops.create(alice, "s", "world", 1, 64, 2, "D", "diamond", "Diamond", 4, Money.of(100), true);
        long buy = shops.create(alice, "s", "world", 5, 64, 2, "C", "cobblestone", "Cobblestone", 64, Money.of(30),
                false);
        var selling = shops.get(sell);
        assertEquals("Alice", selling.ownerName());
        assertEquals(List.of(sell), shops.find("diamond", true, 10).stream().map(sh.aki.ballast.core.shop.Shop::id)
                .toList());

        // Bob buys twice from the shop: 200, 10 kept as the 5% fee.
        assertEquals(Status.OK, shops.pay(selling, bob, 2, 0.05));
        assertEquals(Money.of(800), store.account(bob).orElseThrow().balance());
        assertEquals(Money.of(1190), store.account(alice).orElseThrow().balance());
        // Bob sells cobblestone to Alice's buying shop: Alice pays.
        assertEquals(Status.OK, shops.pay(shops.get(buy), bob, 1, 0));
        assertEquals(Money.of(830), store.account(bob).orElseThrow().balance());
        assertEquals(Status.NOT_ENOUGH, shops.pay(selling, bob, 9, 0));
        assertEquals(Money.of(830), store.account(bob).orElseThrow().balance());

        shops.delete(sell);
        assertEquals(null, shops.get(sell));
        assertEquals(1, shops.owned(alice).size());
    }

    @Test
    void migratingAgainChangesNothing() throws Exception {
        store.open(alice, "Alice", START);
        store.migrate();
        assertEquals(START, store.account(alice).orElseThrow().balance());
    }

    @Test
    void aNewPlayerGetsTheStartingBalanceOnce() throws Exception {
        assertEquals(START, store.open(alice, "Alice", START).balance());
        store.withdraw(alice, Money.of(400), Reason.ADMIN, null);
        assertEquals(Money.of(600), store.open(alice, "Alice", START).balance());

        List<LedgerEntry> history = store.history(alice, 10);
        assertEquals(2, history.size());
        LedgerEntry first = history.get(1);
        assertEquals(Reason.STARTING, first.reason());
        assertNull(first.payer());
        assertEquals(alice, first.payee());
        assertEquals("test", first.server());
    }

    @Test
    void findsPlayersByTheirLatestNameInAnyCase() throws Exception {
        store.open(alice, "Alice", START);
        store.open(alice, "Alicia", START);
        assertEquals(alice, store.byName("aLiCiA").orElseThrow().id());
        assertTrue(store.byName("Alice").isEmpty());
    }

    @Test
    void paymentsMoveMoneyAndAreRecorded() throws Exception {
        store.open(alice, "Alice", START);
        store.open(bob, "Bob", START);

        Result r = store.transfer(alice, bob, Money.of(300), Reason.PAY, "thanks");
        assertEquals(Status.OK, r.status());
        assertEquals(Money.of(700), r.balance());
        assertEquals(Money.of(1300), store.account(bob).orElseThrow().balance());

        LedgerEntry e = store.history(bob, 1).getFirst();
        assertEquals(alice, e.payer());
        assertEquals(bob, e.payee());
        assertEquals(Money.of(300), e.amount());
        assertEquals("thanks", e.note());
    }

    @Test
    void aPaymentThatCannotHappenChangesNothing() throws Exception {
        store.open(alice, "Alice", START);
        store.open(bob, "Bob", START);
        long before = store.lastId();

        assertEquals(Status.NOT_ENOUGH, store.transfer(alice, bob, Money.of(1001), Reason.PAY, null).status());
        assertEquals(Status.NO_ACCOUNT, store.transfer(alice, UUID.randomUUID(), Money.of(1), Reason.PAY, null).status());
        assertEquals(Status.NO_ACCOUNT, store.transfer(UUID.randomUUID(), alice, Money.of(1), Reason.PAY, null).status());
        assertEquals(Status.INVALID, store.transfer(alice, alice, Money.of(1), Reason.PAY, null).status());
        assertEquals(Status.INVALID, store.transfer(alice, bob, Money.ZERO, Reason.PAY, null).status());

        assertEquals(START, store.account(alice).orElseThrow().balance());
        assertEquals(START, store.account(bob).orElseThrow().balance());
        assertEquals(before, store.lastId());
    }

    @Test
    void balancesCannotOverflow() throws Exception {
        store.open(alice, "Alice", START);
        store.open(bob, "Bob", START);
        assertEquals(Status.TOO_MUCH,
                store.deposit(alice, Money.of(Long.MAX_VALUE - 999), Reason.ADMIN, null).status());
        store.deposit(bob, Money.of(Long.MAX_VALUE - 1000), Reason.ADMIN, null);
        assertEquals(Status.TOO_MUCH, store.transfer(alice, bob, Money.of(1), Reason.PAY, null).status());
        assertEquals(START, store.account(alice).orElseThrow().balance());
    }

    @Test
    void settingABalanceRecordsTheDifference() throws Exception {
        store.open(alice, "Alice", START);
        store.set(alice, Money.of(1500), Reason.ADMIN, null);
        store.set(alice, Money.of(200), Reason.ADMIN, null);
        assertEquals(Money.of(200), store.account(alice).orElseThrow().balance());

        List<LedgerEntry> h = store.history(alice, 2);
        assertEquals(Money.of(1300), h.get(0).amount());
        assertEquals(alice, h.get(0).payer());
        assertEquals(Money.of(500), h.get(1).amount());
        assertEquals(alice, h.get(1).payee());
        assertEquals(Status.NO_ACCOUNT, store.set(bob, Money.of(1), Reason.ADMIN, null).status());
    }

    @Test
    void readsNewEntriesInOrder() throws Exception {
        long start = store.lastId();
        store.open(alice, "Alice", START);
        store.open(bob, "Bob", START);
        store.transfer(alice, bob, Money.of(5), Reason.PAY, null);
        List<LedgerEntry> after = store.after(start, 10);
        assertEquals(3, after.size());
        assertEquals(Reason.PAY, after.get(2).reason());
        assertEquals(after.get(2).id(), store.lastId());
    }

    @Test
    void listsTheRichestFirst() throws Exception {
        store.open(alice, "Alice", START);
        store.open(bob, "Bob", Money.of(5000));
        assertEquals(List.of("Bob", "Alice"), store.top(10).stream().map(Account::name).toList());
    }

    @Test
    void paymentsAtTheSameTimeNeverCreateOrLoseMoney() throws Exception {
        List<UUID> players = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            UUID id = UUID.randomUUID();
            players.add(id);
            store.open(id, "p" + i, Money.of(100));
        }
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Future<?>> jobs = new ArrayList<>();
        for (int t = 0; t < 8; t++) {
            int seed = t;
            jobs.add(pool.submit(() -> {
                Random random = new Random(seed);
                for (int i = 0; i < 50; i++) {
                    UUID from = players.get(random.nextInt(4));
                    UUID to = players.get(random.nextInt(4));
                    store.transfer(from, to, Money.of(1 + random.nextInt(30)), Reason.PAY, null);
                }
                return null;
            }));
        }
        for (Future<?> job : jobs) {
            job.get();
        }
        pool.shutdown();
        long total = 0;
        for (UUID id : players) {
            total += store.account(id).orElseThrow().balance().amount();
        }
        assertEquals(400, total);
    }
}
