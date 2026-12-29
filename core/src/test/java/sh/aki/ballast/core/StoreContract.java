package sh.aki.ballast.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.IntFunction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sh.aki.ballast.core.jobs.ActionType;
import sh.aki.ballast.core.jobs.BoostStore;
import sh.aki.ballast.core.jobs.JobStats;
import sh.aki.ballast.core.jobs.JobStore;
import sh.aki.ballast.core.jobs.Membership;
import sh.aki.ballast.core.jobs.Payout;
import sh.aki.ballast.core.jobs.Quest;
import sh.aki.ballast.core.jobs.QuestStore;
import sh.aki.ballast.core.land.Box;
import sh.aki.ballast.core.land.Claim;
import sh.aki.ballast.core.land.Flag;
import sh.aki.ballast.core.land.LandStore;
import sh.aki.ballast.core.land.LandTrade;
import sh.aki.ballast.core.land.Option;
import sh.aki.ballast.core.land.Plot;
import sh.aki.ballast.core.land.Role;
import sh.aki.ballast.core.market.AuctionStore;
import sh.aki.ballast.core.market.DeliveryStore;
import sh.aki.ballast.core.market.Listing;
import sh.aki.ballast.core.market.Mail;
import sh.aki.ballast.core.market.MarketStore;
import sh.aki.ballast.core.market.OrderStore;
import sh.aki.ballast.core.market.PriceHistory;
import sh.aki.ballast.core.market.PriceIndex;
import sh.aki.ballast.core.shop.Shop;
import sh.aki.ballast.core.shop.ShopStore;
import sh.aki.ballast.core.tuning.Mode;
import sh.aki.ballast.core.tuning.TuningStore;
import sh.aki.ballast.core.web.WebStore;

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
            for (String t : List.of("accounts", "ledger", "meta", "job_members", "job_stats", "listings", "mail", "deliveries", "shops", "shops_on_map", "auctions", "orders", "claims", "claim_people", "land_sales", "plots", "quests", "boosts", "web_tokens", "web_sessions", "price_index", "tuning", "tuning_log", "tuning_versions")) {
                s.execute("DROP TABLE IF EXISTS " + prefix + t);
            }
        }
        db.close();
    }

    @Test
    void housekeepingDeletesOnlyWhatIsOldAndDone() throws Exception {
        new MarketStore(store).migrate();
        new MarketStore(store).migrate(); // again: indexes already there
        store.migrate();
        new BoostStore(store).migrate();
        long day = 86_400_000L;
        long now = 1_000 * day;
        long old = now - 200 * day;
        long recent = now - 5 * day;
        try (Connection c = db.getConnection(); Statement s = c.createStatement()) {
            String mail = "INSERT INTO " + prefix + "mail (player, item, note, created, claimed) VALUES ('" + alice
                    + "', 'x', NULL, ";
            s.execute(mail + old + ", 1)");     // goes
            s.execute(mail + old + ", 0)");     // never claimed: stays
            s.execute(mail + recent + ", 1)");  // claimed lately: stays
            String listing = "INSERT INTO " + prefix + "listings (seller, item, item_key, item_name, amount, price, "
                    + "created, expires, status, buyer, closed, server) VALUES ('" + alice + "', 'x', 'stone', 'Stone', 1, "
                    + "10, 0, 0, ";
            s.execute(listing + "'SOLD', NULL, " + old + ", 'test')");       // goes
            s.execute(listing + "'SOLD', NULL, " + recent + ", 'test')");    // stays
            s.execute(listing + "'ACTIVE', NULL, NULL, 'test')");            // open: stays
            s.execute("INSERT INTO " + prefix + "boosts (job, multiplier, starts, ends, note) VALUES (NULL, 2, 0, "
                    + old + ", 'x')");
        }
        store.open(alice, "Alice", START);
        store.deposit(alice, Money.of(5), Reason.ADMIN, null);
        store.deposit(alice, Money.of(7), Reason.ADMIN, null);
        try (Connection c = db.getConnection(); Statement s = c.createStatement()) {
            s.execute("UPDATE " + prefix + "ledger SET at = " + old + " WHERE amount = 5");
            s.execute("UPDATE " + prefix + "ledger SET at = " + recent + " WHERE amount <> 5");
        }
        Housekeeping h = new Housekeeping(store);
        Set<String> tables = Set.of("mail", "listings", "boosts");
        assertEquals(Map.of("mail", 1, "listings", 1, "boosts", 1), h.run(now, tables, 0));
        assertEquals(Map.of(), h.run(now, tables, 0), "nothing left to delete");
        // history-days below the floor still keeps 30 days.
        assertEquals(Map.of("ledger", 1), h.run(now, tables, 1));
        assertEquals(1012, store.account(alice).orElseThrow().balance().amount(),
                "balances don't depend on the ledger");
    }

    @Test
    void jobPayoutsPayAndSaveProgressTogether() throws Exception {
        JobStore jobs = new JobStore(store,
                ZoneOffset.UTC);
        jobs.migrate();
        jobs.migrate();
        store.open(alice, "Alice", START);
        jobs.save(alice, new Membership("miner", 1, 0, true));

        jobs.pay(List.of(new Payout(alice, "miner", Money.of(25), 50, 3, 2, 40)));
        jobs.pay(List.of(new Payout(alice, "miner", Money.ZERO, 1, 1, 2, 41)));

        assertEquals(Money.of(1025), store.account(alice).orElseThrow().balance());
        LedgerEntry e = store.history(alice, 1).getFirst();
        assertEquals(Reason.JOB, e.reason());
        assertEquals("miner", e.note());
        Membership m = jobs.load(alice).get("miner");
        assertEquals(2, m.level());
        assertEquals(41, m.xp(), 1e-9);
        JobStats s = jobs.stats(7).getFirst();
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
        MarketStore market = new MarketStore(store);
        market.migrate();
        market.migrate();
        store.open(alice, "Alice", START);
        store.open(bob, "Bob", START);

        var listed = market.list(alice, "ITEMDATA", "diamond", "Diamond", 4, Money.of(400), Money.of(4),
                clock.get() + 100_000, "test");
        assertEquals(Status.OK, listed.status());
        assertEquals(Money.of(996), store.account(alice).orElseThrow().balance());
        assertEquals(1, market.count(alice));
        assertEquals("Alice", market.browse(null, null, List.of(), MarketStore.Sort.NEWEST, 0, 10)
                .getFirst().sellerName());
        assertEquals(1, market.browse("diamond", null, List.of(), MarketStore.Sort.CHEAPEST, 0, 10)
                .size());
        assertEquals(1, market.browse(null, "DIAM", List.of(), MarketStore.Sort.NEWEST, 0, 10).size());
        assertEquals(1, market.browse(null, "ダイヤ", List.of("coal", "diamond"), MarketStore.Sort.NEWEST, 0, 10).size());
        assertEquals(0, market.browse(null, "石炭", List.of("coal"), MarketStore.Sort.NEWEST, 0, 10).size());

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
        MarketStore market = new MarketStore(store);
        market.migrate();
        store.open(alice, "Alice", START);
        store.open(bob, "Bob", Money.of(10));
        long a = market.list(alice, "A", "stone", "Stone", 1, Money.of(5), Money.ZERO, clock.get() + 1_000_000, "t")
                .id();
        long b = market.list(alice, "B", "dirt", "Dirt", 1, Money.of(5), Money.ZERO, clock.get() + 5, "t").id();
        long c = market.list(alice, "C", "sand", "Sand", 1, Money.of(50), Money.ZERO, clock.get() + 1_000_000, "t")
                .id();

        assertEquals(Status.NOT_ENOUGH, market.buy(c, bob, 0).status());
        assertEquals(1, market.browse("sand", null, List.of(), MarketStore.Sort.NEWEST, 0, 10).size());
        assertTrue(market.cancel(a, alice));
        assertTrue(!market.cancel(a, alice));
        clock.addAndGet(100);
        assertEquals(List.of(b), market.expire(10).stream().map(Listing::id).toList());
        assertTrue(market.expire(10).isEmpty());
        assertEquals(Status.NO_ACCOUNT, market.buy(b, bob, 0).status());
        assertEquals(List.of("A", "B"), market.mail(alice, 10).stream().map(Mail::item)
                .toList());
    }

    @Test
    void onlyOneBuyerGetsAListing() throws Exception {
        MarketStore market = new MarketStore(store);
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
        MarketStore market = new MarketStore(store);
        market.migrate();
        AuctionStore auctions = new AuctionStore(store, market);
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

    /** A payout for someone whose level is not known here must not put them back to level 1. */
    @Test
    void aPayoutWithoutALevelKeepsTheSavedOne() throws Exception {
        JobStore jobs = new JobStore(store, ZoneOffset.UTC);
        jobs.migrate();
        store.open(alice, "Alice", START);
        jobs.save(alice, new Membership("miner", 7, 42, true));
        jobs.pay(List.of(new Payout(alice, "miner", Money.of(5), 1, 1, 0, 0)));
        assertEquals(7, jobs.load(alice).get("miner").level());
        assertEquals(1005, store.account(alice).orElseThrow().balance().amount());
    }

    /** A seller who can't be paid (no account) must not keep the other auctions from ending. */
    @Test
    void oneBrokenAuctionDoesNotStopTheOthers() throws Exception {
        MarketStore market = new MarketStore(store);
        market.migrate();
        AuctionStore auctions = new AuctionStore(store, market);
        auctions.migrate();
        store.open(alice, "Alice", START);
        store.open(bob, "Bob", START);
        long broken = auctions.start(UUID.randomUUID(), "x", "stone", "Stone", 1, Money.of(1), clock.get() + 10, "s");
        auctions.bid(broken, bob, Money.of(10), 0.05, 0);
        auctions.start(alice, "y", "dirt", "Dirt", 1, Money.of(1), clock.get() + 20, "s");
        clock.addAndGet(1000);
        assertEquals(1, auctions.settle(0, 100).size());
        assertEquals(1, market.mailCount(alice));
    }

    @Test
    void onlyOneOfTwoEqualBidsWins() throws Exception {
        MarketStore market = new MarketStore(store);
        market.migrate();
        AuctionStore auctions = new AuctionStore(store, market);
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
        MarketStore market = new MarketStore(store);
        market.migrate();
        OrderStore orders = new OrderStore(store, market);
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
        MarketStore market = new MarketStore(store);
        market.migrate();
        OrderStore orders = new OrderStore(store, market);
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

    private static Claim land(UUID owner, int x1, int z1, int x2, int z2) {
        return new Claim(0, owner, null, "home", "s",
                Box.of("w", x1, z1, x2, z2), Claim.defaultFlags(),
                Set.of(), Map.of(), 5_000, 0);
    }

    @Test
    void webTokensWorkOnceAndSessionsRunOut() throws Exception {
        var web = new WebStore(store);
        web.migrate();
        web.migrate();
        clock.set(1000);
        String token = web.issue(alice, true, 300_000);
        assertEquals(43, token.length());
        assertEquals(null, web.redeem("nonsense", 1000));
        String session = web.redeem(token, 86_400_000);
        assertTrue(session != null);
        assertEquals(null, web.redeem(token, 86_400_000));
        var s = web.session(session);
        assertEquals(alice, s.player());
        assertTrue(s.admin());
        assertEquals(null, web.session(token));
        // Admin sessions can be made shorter.
        long before = clock.get();
        var shortOne = web.session(web.redeem(web.issue(alice, true, 1000), 86_400_000, 50_000));
        assertTrue(shortOne.admin() && !shortOne.market());
        var trader = web.session(web.redeem(web.issue(bob, false, true, 1000), 86_400_000));
        assertTrue(!trader.admin() && trader.market());
        assertTrue(shortOne.expires() < before + 60_000);
        // An old token is used up but starts nothing.
        String old = web.issue(bob, false, 300_000);
        // (The test clock ticks on every read.)
        clock.set(1000 + 400_000);
        assertEquals(null, web.redeem(old, 1000));
        assertEquals(null, web.redeem(old, 1000));
        // Sessions run out, and can be ended.
        clock.set(1000 + 2 * 86_400_000);
        assertEquals(null, web.session(session));
        clock.set(5000);
        String again = web.redeem(web.issue(bob, false, 1000), 10_000);
        assertEquals(bob, web.session(again).player());
        web.end(again);
        assertEquals(null, web.session(again));
        web.redeem(web.issue(bob, false, 1000), 10_000);
        web.redeem(web.issue(bob, false, 1000), 10_000);
        assertEquals(3, web.endAll(bob)); // With the trader session above.
        web.forget();
    }

    @Test
    void questsPayOnceAndBoostsAreShared() throws Exception {
        var quests = new QuestStore(store);
        quests.migrate();
        quests.migrate();
        store.open(alice, "Alice", START);
        var mk = (IntFunction<Quest>) slot ->
                new Quest(alice, "d100", slot, "miner",
                        ActionType.BREAK, "stone", 10, 0, Money.of(70 + slot), false);
        quests.create(List.of(mk.apply(0), mk.apply(1)));
        // Made again elsewhere with other numbers: the first stays.
        quests.create(List.of(new Quest(alice, "d100", 0, "fisher",
                ActionType.FISH, "cod", 1, 0, Money.of(9999), false)));
        var loaded = quests.load(alice, List.of("d100", "w14"));
        assertEquals(2, loaded.size());
        assertEquals("stone", loaded.getFirst().target());
        quests.progress(List.of(loaded.getFirst().withProgress(4)));
        quests.progress(List.of(loaded.getFirst().withProgress(2)));
        assertEquals(4, quests.load(alice, List.of("d100")).getFirst().progress());
        assertEquals(Status.OK, quests.complete(loaded.getFirst()));
        assertEquals(Status.NO_ACCOUNT, quests.complete(loaded.getFirst()));
        assertEquals(Money.of(1070), store.account(alice).orElseThrow().balance());
        var after = quests.load(alice, List.of("d100")).getFirst();
        assertTrue(after.done());
        assertEquals(10, after.progress());
        assertEquals(2, quests.forget(101));
        assertEquals(0, quests.load(alice, List.of("d100")).size());

        var boosts = new BoostStore(store);
        boosts.migrate();
        boosts.start(null, 2, 1000, 5000, "weekend");
        boosts.start("miner", 1.5, 3000, 9000, "mining week");
        var now = boosts.current(2000);
        assertEquals(2, now.size());
        assertEquals(2.0, BoostStore.multiplier(now, "fisher", 2000), 1e-9);
        assertEquals(3.0, BoostStore.multiplier(now, "miner", 4000), 1e-9);
        assertEquals(1.5, BoostStore.multiplier(boosts.current(6000), "miner", 6000), 1e-9);
        assertEquals(1, boosts.stop(6000));
        assertEquals(0, boosts.current(6000).size());
    }

    @Test
    void soldOrResizedLandCanNotBeTakenBack() throws Exception {
        var lands = new LandStore(store);
        lands.migrate();
        var trade = new LandTrade(store, lands);
        store.open(alice, "Alice", START);
        store.open(bob, "Bob", START);
        var home = lands.create(land(alice, 0, 0, 19, 19), 0, 3).claim();
        assertTrue(trade.offer(home.id(), alice, Money.of(500)));
        // Shrunk after the buyer looked: the buyer doesn't pay for the smaller land.
        var small = lands.resize(home, Box.of("w", 0, 0, 9, 9), 0, 0, 3);
        assertEquals(Status.OK, small.status());
        assertEquals(Status.NO_ACCOUNT, trade.buy(home, bob, Money.of(500), 0, 5));
        assertEquals(Money.of(1000), store.account(bob).orElseThrow().balance());
        // Bought as it is now; the seller's old dialogs can no longer give it up or shrink it for a refund.
        assertEquals(Status.OK, trade.buy(small.claim(), bob, Money.of(500), 0, 5));
        assertTrue(!lands.delete(small.claim(), 100));
        assertEquals(Status.NO_ACCOUNT, lands.resize(small.claim(), Box.of("w", 0, 0, 4, 4),
                0, 100, 3).status());
        assertEquals(Money.of(1500), store.account(alice).orElseThrow().balance());
        assertEquals(bob, lands.get(home.id()).owner());
    }

    @Test
    void aStoppedServerPutsTaxAndRentsOff() throws Exception {
        var lands = new LandStore(store);
        lands.migrate();
        var trade = new LandTrade(store, lands);
        store.open(alice, "Alice", START);
        store.open(bob, "Bob", START);
        long hour = 3_600_000L;
        assertEquals(0, lands.running("s", hour));
        var home = lands.create(land(alice, 0, 0, 19, 19), 0, 3).claim();
        var plot = trade.createPlot(Plot.of(home.id(), "Room", "w", 1, 64, 1, 3, 70, 3, Money.of(1)));
        var free = trade.createPlot(Plot.of(home.id(), "Free", "w", 5, 64, 5, 7, 70, 7, Money.of(1)));
        assertEquals(Status.OK, trade.rent(plot, bob, 1, store.now()));
        long tax = lands.get(home.id()).paidUntil();
        long rent = trade.plot(plot.id()).paidUntil();
        // A quick restart changes nothing, and neither does another server's stop.
        clock.addAndGet(hour / 2);
        assertEquals(0, lands.running("s", hour));
        assertEquals(0, lands.running("other", hour));
        clock.addAndGet(10 * hour);
        assertTrue(lands.running("other", hour) >= 10 * hour);
        assertEquals(tax, lands.get(home.id()).paidUntil());
        // A long one puts both off by its length, once.
        long stopped = lands.running("s", hour);
        assertTrue(stopped >= 10 * hour);
        assertEquals(tax + stopped, lands.get(home.id()).paidUntil());
        assertEquals(rent + stopped, trade.plot(plot.id()).paidUntil());
        assertEquals(0, trade.plot(free.id()).paidUntil());
        assertEquals(0, lands.running("s", hour));
        assertEquals(tax + stopped, lands.get(home.id()).paidUntil());
    }

    @Test
    void rentedOrResizedLandIsNotGivenUp() throws Exception {
        var lands = new LandStore(store);
        lands.migrate();
        var trade = new LandTrade(store, lands);
        store.open(alice, "Alice", START);
        store.open(bob, "Bob", START);
        var home = lands.create(land(alice, 0, 0, 19, 19), 0, 3).claim();
        var plot = trade.createPlot(Plot.of(home.id(), "Room", "w", 1, 64, 1, 3, 70, 3, Money.of(50)));
        long now = store.now();
        assertEquals(Status.OK, trade.rent(plot, bob, 1, now));
        assertTrue(!lands.giveUp(home, 100));
        assertTrue(!trade.deletePlot(plot.id()));
        assertTrue(trade.vacate(trade.plot(plot.id())));
        assertTrue(trade.deletePlot(plot.id()));
        // Made smaller for a refund first: the refund for the bigger land is not paid too.
        var small = lands.resize(home, Box.of("w", 0, 0, 9, 9), 0, 0, 3).claim();
        assertTrue(!lands.giveUp(home, 100));
        assertTrue(lands.giveUp(small, 50));
        assertEquals(Money.of(1100), store.account(alice).orElseThrow().balance());
    }

    @Test
    void landIsSoldAndPlotsAreRented() throws Exception {
        var lands = new LandStore(store);
        lands.migrate();
        var trade = new LandTrade(store, lands);
        store.open(alice, "Alice", START);
        store.open(bob, "Bob", START);
        store.open(carolId(), "Carol", START);
        var home = lands.create(land(alice, 0, 0, 9, 9), 0, 3).claim();
        lands.setRole(home.id(), carolId(), Role.MEMBER);

        // A plot is rented for days at a time, the rent going to the land's owner.
        var plot = trade.createPlot(Plot.of(home.id(), "Room 1", "w", 1, 64, 1, 3, 70, 3,
                Money.of(50)));
        assertEquals(Status.INVALID, trade.rent(plot, alice, 1, 1000));
        long day = 86_400_000L;
        assertEquals(Status.OK, trade.rent(plot, bob, 2, 1000));
        assertEquals(Money.of(900), store.account(bob).orElseThrow().balance());
        assertEquals(Money.of(1100), store.account(alice).orElseThrow().balance());
        var rented = trade.plot(plot.id());
        assertEquals(bob, rented.tenant());
        assertEquals("Bob", rented.tenantName());
        assertEquals(1000 + 2 * day, rented.paidUntil());
        // Someone else can't take it; the tenant can add days; a changed rent isn't paid unseen.
        assertEquals(Status.NO_ACCOUNT, trade.rent(rented, carolId(), 1, 2000));
        assertEquals(Status.OK, trade.rent(rented, bob, 1, 2000));
        assertEquals(1000 + 3 * day, trade.plot(plot.id()).paidUntil());
        var dearer = new Plot(plot.id(), plot.claimId(), plot.name(), plot.world(), 1, 64, 1,
                3, 70, 3, Money.of(5), null, null, 0);
        assertEquals(Status.NO_ACCOUNT, trade.rent(dearer, bob, 1, 2000));
        assertEquals(Status.NOT_ENOUGH, trade.rent(trade.plot(plot.id()), bob, 1000, 3000));
        assertEquals(1, trade.rentedBy(bob).size());

        // When it runs out it is free again, once.
        assertEquals(0, trade.expire("s", 1000 + 3 * day - 1).size());
        assertEquals(1, trade.expire("s", 1000 + 10 * day).size());
        assertEquals(0, trade.expire("s", 1000 + 10 * day).size());
        assertEquals(null, trade.plot(plot.id()).tenant());
        assertEquals(Status.OK, trade.rent(trade.plot(plot.id()), carolId(), 1, 1000 + 10 * day));

        // Selling: only at the price on offer, never your own, and roles go with the old owner.
        assertTrue(trade.offer(home.id(), alice, Money.of(300)));
        assertEquals(1, trade.forSale(10).size());
        assertEquals(Money.of(300), trade.price(home.id()));
        assertEquals(Status.INVALID, trade.buy(home, alice, Money.of(300), 0.1, 5));
        assertEquals(Status.NO_ACCOUNT, trade.buy(home, bob, Money.of(200), 0.1, 5));
        assertEquals(Status.TOO_MUCH, trade.buy(home, bob, Money.of(300), 0.1, 0));
        long aliceBefore = store.account(alice).orElseThrow().balance().amount();
        long bobBefore = store.account(bob).orElseThrow().balance().amount();
        assertEquals(Status.OK, trade.buy(home, bob, Money.of(300), 0.1, 5));
        assertEquals(aliceBefore + 270, store.account(alice).orElseThrow().balance().amount());
        assertEquals(bobBefore - 300, store.account(bob).orElseThrow().balance().amount());
        var bought = lands.get(home.id());
        assertEquals(bob, bought.owner());
        assertEquals(Role.VISITOR, bought.role(carolId()));
        assertEquals(0, trade.forSale(10).size());
        assertEquals(Status.NO_ACCOUNT, trade.buy(home, carolId(), Money.of(300), 0.1, 5));
        // The tenant stays; rent now goes to Bob.
        assertEquals(carolId(), trade.plot(plot.id()).tenant());
        long bobNow = store.account(bob).orElseThrow().balance().amount();
        assertEquals(Status.OK, trade.rent(trade.plot(plot.id()), carolId(), 1, 1000 + 10 * day));
        assertEquals(bobNow + 50, store.account(bob).orElseThrow().balance().amount());

        // Giving land up takes its plots and offer with it.
        assertTrue(!trade.offer(home.id(), alice, Money.of(1)));
        assertTrue(trade.offer(home.id(), bob, Money.of(1)));
        assertTrue(lands.delete(bought, 0));
        assertEquals(null, trade.plot(plot.id()));
        assertEquals(0, trade.forSale(10).size());
    }

    @Test
    void landIsPaidForAndKeptApart() throws Exception {
        var lands = new LandStore(store);
        lands.migrate();
        lands.migrate();
        store.open(alice, "Alice", START);
        store.open(bob, "Bob", START);
        var home = lands.create(land(alice, 0, 0, 9, 9), 400, 3);
        assertEquals(Status.OK, home.status());
        assertEquals(Money.of(600), store.account(alice).orElseThrow().balance());
        // Too close to Alice's land for Bob; fine for Alice herself; overlapping is never fine.
        var close = lands.create(land(bob, 12, 0, 20, 9), 10, 3);
        assertEquals(Status.INVALID, close.status());
        assertEquals(home.claim().id(), close.claim().id());
        assertEquals(Money.of(1000), store.account(bob).orElseThrow().balance());
        assertEquals(Status.OK, lands.create(land(bob, 13, 0, 20, 9), 10, 3).status());
        assertEquals(Status.OK, lands.create(land(alice, 0, 10, 9, 12), 10, 3).status());
        assertEquals(Status.INVALID, lands.create(land(alice, 5, 5, 6, 6), 0, 3).status());
        assertEquals(Status.NOT_ENOUGH, lands.create(land(alice, 0, 100, 9, 109), 5000, 3).status());
        assertEquals(2, lands.count(alice));
        // Another world, or another server's world with the same name, is somewhere else.
        var there = land(bob, 0, 0, 9, 9);
        there = new Claim(0, bob, null, "x", "other", there.box(), there.flags(),
                there.options(), there.people(), 0, 0);
        assertEquals(Status.OK, lands.create(there, 0, 3).status());

        // Growing pays the difference, shrinking gives some back; land can't grow into Bob's.
        var claim = home.claim();
        var grown = lands.resize(claim, Box.of("w", -2, 0, 9, 9), 80, 0, 3);
        assertEquals(Money.of(510), store.account(alice).orElseThrow().balance());
        assertEquals(Status.OK, grown.status());
        assertEquals(Status.INVALID, lands.resize(grown.claim(), Box.of("w", 0, 0, 11, 9),
                50, 0, 3).status());
        var shrunk = lands.resize(grown.claim(), Box.of("w", 0, 0, 4, 9), 0, 100, 3);
        assertEquals(Status.OK, shrunk.status());
        assertEquals(Money.of(610), store.account(alice).orElseThrow().balance());
        // A stale copy can't be resized again.
        assertEquals(Status.NO_ACCOUNT, lands.resize(claim, Box.of("w", 0, 0, 3, 9), 0, 1, 3)
                .status());

        // Roles and settings are kept.
        lands.setRole(claim.id(), bob, Role.MEMBER);
        lands.setRole(claim.id(), carolId(), Role.BANNED);
        lands.saveSettings(shrunk.claim().withName("Base").withOption(Option.PVP, true)
                .withFlag(Role.VISITOR, Flag.ENTER, false));
        var loaded = lands.get(claim.id());
        assertEquals("Base", loaded.name());
        assertEquals("Alice", loaded.ownerName());
        assertEquals(Role.MEMBER, loaded.role(bob));
        assertEquals(Role.BANNED, loaded.role(carolId()));
        assertTrue(loaded.has(Option.PVP));
        assertEquals(false, loaded.allows(UUID.randomUUID(), Flag.ENTER));
        assertEquals(Box.of("w", 0, 0, 4, 9), loaded.box());
        lands.setRole(claim.id(), bob, Role.VISITOR);
        assertEquals(Role.VISITOR, lands.get(claim.id()).role(bob));
        assertEquals(3, lands.load("s").size());

        // Tax moves the paid-until time once; a stale copy can't pay twice.
        assertEquals(Status.OK, lands.payTax(loaded, 90, loaded.paidUntil() + 86_400_000L));
        assertEquals(Status.NO_ACCOUNT, lands.payTax(loaded, 90, loaded.paidUntil() + 86_400_000L));
        assertEquals(Money.of(520), store.account(alice).orElseThrow().balance());
        assertEquals(Status.NOT_ENOUGH, lands.payTax(lands.get(claim.id()), 100_000, 1));

        // Giving land up pays back and frees the ground for Bob.
        assertTrue(lands.delete(lands.get(claim.id()), 50));
        assertEquals(false, lands.delete(loaded, 50));
        assertEquals(Money.of(570), store.account(alice).orElseThrow().balance());
        assertEquals(null, lands.get(claim.id()));
        assertEquals(Status.OK, lands.create(land(bob, 1, 1, 2, 2), 0, 3).status());
    }

    private static UUID carolId() {
        return UUID.fromString("00000000-0000-0000-0000-00000000000c");
    }

    @Test
    void onlyOneOfManyClaimsOnTheSameGroundWins() throws Exception {
        var lands = new LandStore(store);
        lands.migrate();
        List<UUID> players = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            UUID id = UUID.randomUUID();
            players.add(id);
            store.open(id, "p" + i, START);
        }
        ExecutorService pool = Executors.newFixedThreadPool(6);
        List<Future<Status>> tries = new ArrayList<>();
        for (int i = 0; i < players.size(); i++) {
            UUID p = players.get(i);
            int shift = i;
            tries.add(pool.submit(() -> lands.create(land(p, shift, 0, shift + 9, 9), 100, 3).status()));
        }
        int won = 0;
        for (Future<Status> f : tries) {
            if (f.get() == Status.OK) {
                won++;
            }
        }
        pool.shutdown();
        assertEquals(1, won);
        assertEquals(1, lands.load("s").size());
        long total = 0;
        for (UUID p : players) {
            total += store.account(p).orElseThrow().balance().amount();
        }
        assertEquals(6 * 1000 - 100, total);
    }

    @Test
    void tuningKeepsValuesReasonsAndVersions() throws Exception {
        var t = new TuningStore(store);
        t.migrate();
        t.migrate();
        assertEquals(Map.of(), t.load());
        t.set("job.miner", 0.95, Mode.AUTO, "AUTO", "measured 1600");
        t.set("land", 1.2, Mode.MANUAL, "ADMIN", "set by hand");
        var knobs = t.load();
        assertEquals(0.95, knobs.get("job.miner").value());
        assertEquals(Mode.MANUAL, knobs.get("land").mode());
        long v1 = t.saveVersion("first");
        t.set("job.miner", 0.9, Mode.AUTO, "AUTO", "again");
        t.set("job.farmer", 1.1, Mode.AUTO, "AUTO", "new");
        t.note("job.fisher", 1.0, "DRIFT", "far off");
        var log = t.log(10);
        assertEquals(5, log.size());
        assertEquals("DRIFT", log.getFirst().kind());
        assertEquals(1.0, log.get(4).before());
        assertEquals(0.95, log.get(2).before());
        assertEquals(2, t.after(log.get(2).id(), 10).size());
        assertEquals(log.getFirst().id(), t.lastLogId());

        // Rolling back fixes the version's values and resets values it didn't have; hand-set ones stay.
        t.set("land", 1.5, Mode.MANUAL, "ADMIN", "by hand");
        assertTrue(t.restore(v1));
        assertEquals(false, t.restore(v1 + 100));
        knobs = t.load();
        assertEquals(0.95, knobs.get("job.miner").value());
        assertEquals(Mode.FIXED, knobs.get("job.miner").mode());
        assertEquals(1.0, knobs.get("job.farmer").value());
        assertEquals(1.5, knobs.get("land").value());
        assertEquals("first", t.versions(10).getFirst().note());

        // One run a day, whoever asks first.
        assertTrue(t.claimDay(20_000));
        assertEquals(false, t.claimDay(20_000));
        assertEquals(false, t.claimDay(19_999));
        assertTrue(t.claimDay(20_001));
    }

    @Test
    void flowsTellMadeMoneyFromMovedMoney() throws Exception {
        var t = new TuningStore(store);
        t.migrate();
        long since = clock.get();
        store.open(alice, "Alice", START);
        store.open(bob, "Bob", START);
        store.deposit(alice, Money.of(300), Reason.JOB, "miner");
        store.withdraw(bob, Money.of(50), Reason.FEE, "market");
        store.transfer(alice, bob, Money.of(100), Reason.PAY, null);
        var f = t.flows(since);
        assertEquals(Long.valueOf(2000), f.in().get(Reason.STARTING));
        assertEquals(Long.valueOf(300), f.in().get(Reason.JOB));
        assertEquals(Long.valueOf(50), f.out().get(Reason.FEE));
        assertEquals(null, f.in().get(Reason.PAY));
        assertEquals(2250, f.supply());
        assertEquals(2, f.accounts());
        assertEquals(2300, f.totalIn());
        assertEquals(0, t.flows(clock.get() + 1000).totalIn());
    }

    @Test
    void priceHistoryAveragesWhatReallySold() throws Exception {
        var market = new MarketStore(store);
        market.migrate();
        var auctions = new AuctionStore(store, market);
        auctions.migrate();
        store.open(alice, "Alice", START);
        store.open(bob, "Bob", Money.of(100_000));
        long day = 86_400_000L;
        clock.set(100 * day + 1000);
        long a = market.list(alice, "X", "diamond", "Diamond", 2, Money.of(200), Money.ZERO, clock.get() + day, "t").id();
        market.buy(a, bob, 0);
        long b = market.list(alice, "X", "diamond", "Diamond", 1, Money.of(400), Money.ZERO, clock.get() + day, "t").id();
        market.buy(b, bob, 0);
        market.list(alice, "X", "diamond", "Diamond", 1, Money.of(9999), Money.ZERO, clock.get() + day, "t");
        long au = auctions.start(alice, "X", "diamond", "Diamond", 4, Money.of(10), clock.get() + 1000, "t");
        auctions.bid(au, bob, Money.of(800), 0.05, 0);
        clock.set(102 * day + 5000);
        auctions.settle(0, 10);
        var history = new PriceHistory(store, ZoneOffset.UTC);
        var days = history.history("DIAMOND", 4, 1);
        assertEquals(4, days.size());
        assertEquals(LocalDate.ofEpochDay(99), days.get(0).from());
        assertTrue(Double.isNaN(days.get(0).unit()));
        // The auction counts on the day it ended, not the day it was settled.
        assertEquals(200.0, days.get(1).unit(), 1e-9);
        assertEquals(7, days.get(1).sold());
        assertEquals(0, days.get(2).sold());
        assertEquals(0, days.get(3).sold());
        var weeks = history.history("diamond", 1, 7);
        assertEquals(7, weeks.getFirst().sold());
        assertEquals(1400, weeks.getFirst().money());
    }

    @Test
    void ranksCountTheRicher() throws Exception {
        store.open(alice, "Alice", Money.of(500));
        store.open(bob, "Bob", Money.of(900));
        store.open(carolId(), "Carol", Money.of(500));
        assertEquals(1, store.rank(bob));
        assertEquals(2, store.rank(alice));
        assertEquals(2, store.rank(carolId()));
        assertEquals(0, store.rank(UUID.randomUUID()));
    }

    @Test
    void thingsInTheMailboxCanBeListedOnce() throws Exception {
        var market = new MarketStore(store);
        market.migrate();
        store.open(alice, "Alice", START);
        store.open(bob, "Bob", START);
        long id = market.list(alice, "GEM", "diamond", "Diamond", 2, Money.of(100), Money.ZERO,
                clock.get() + 1_000_000, "t").id();
        assertEquals(Status.OK, market.buy(id, bob, 0).status());
        long mail = market.mail(bob, 10).getFirst().id();
        // Someone else's mail, or a fee they can't pay, changes nothing.
        assertEquals(Status.INVALID, market.listFromMail(mail, alice, "diamond", "Diamond", 2, Money.of(150),
                Money.ZERO, clock.get() + 1_000_000, "t", 5).status());
        assertEquals(Status.NOT_ENOUGH, market.listFromMail(mail, bob, "diamond", "Diamond", 2, Money.of(150),
                Money.of(5_000), clock.get() + 1_000_000, "t", 5).status());
        assertEquals(1, market.mailCount(bob));
        var listed = market.listFromMail(mail, bob, "diamond", "Diamond", 2, Money.of(150), Money.of(3),
                clock.get() + 1_000_000, "t", 5);
        assertEquals(Status.OK, listed.status());
        assertEquals(0, market.mailCount(bob));
        assertEquals(Money.of(897), store.account(bob).orElseThrow().balance());
        assertEquals("GEM", market.listing(listed.id()).item());
        assertEquals(Status.INVALID, market.listFromMail(mail, bob, "diamond", "Diamond", 2, Money.of(150),
                Money.ZERO, clock.get() + 1_000_000, "t", 5).status());
        // At the limit: nothing changes, and the mail stays.
        long back = market.list(alice, "GEM2", "diamond", "Diamond", 1, Money.of(10), Money.ZERO,
                clock.get() + 1_000_000, "t").id();
        assertEquals(Status.OK, market.buy(back, bob, 0).status());
        long second = market.mail(bob, 10).getFirst().id();
        var full = market.listFromMail(second, bob, "diamond", "Diamond", 1, Money.of(10), Money.ZERO,
                clock.get() + 1_000_000, "t", 1);
        assertEquals(MarketStore.LIMIT, full.id());
        assertEquals(1, market.mailCount(bob));
    }

    @Test
    void thePriceIndexFollowsWhatSold() throws Exception {
        var market = new MarketStore(store);
        market.migrate();
        new AuctionStore(store, market).migrate();
        var index = new PriceIndex(store, ZoneOffset.UTC);
        index.migrate();
        store.open(alice, "Alice", Money.of(1_000_000));
        store.open(bob, "Bob", Money.of(1_000_000));
        long day = 86_400_000L;
        // Three things at 10 each in the first week, 11 in the second; a fourth sold only once doesn't count.
        for (String key : List.of("a", "b", "c")) {
            sell(market, key, 10, 4, 101 * day);
            sell(market, key, 11, 4, 110 * day);
        }
        sell(market, "d", 500, 1, 110 * day);
        for (long d = 100; d <= 113; d++) {
            index.update(d);
        }
        assertEquals(100, index.get(106).value(), 1e-9);
        var now = index.get(113);
        assertEquals(110, now.value(), 1e-6);
        assertEquals(3, now.items());
        assertEquals(12, now.sales());
        // Worked out once; later sales don't change a day already kept.
        sell(market, "a", 50, 4, 112 * day);
        assertEquals(110, index.update(113).value(), 1e-6);
        assertEquals(14, index.recent(100).size());
        assertEquals(113, index.recent(1).getFirst().day());
        // Too few things in common: the value stays.
        assertEquals(110, index.update(120).value(), 1e-6);
        // After a gap of weeks the chain carries on from the last value instead of starting at 100.
        assertEquals(110, index.update(160).value(), 1e-6);
    }

    private void sell(MarketStore market, String key, long unit, int amount, long at)
            throws Exception {
        clock.set(at);
        long id = market.list(alice, "X", key, key, amount, Money.of(unit * amount), Money.ZERO, at + 1_000_000, "t")
                .id();
        assertEquals(Status.OK, market.buy(id, bob, 0).status());
    }

    @Test
    void shopsPayTheRightWayRound() throws Exception {
        ShopStore shops = new ShopStore(store);
        shops.migrate();
        shops.migrate();
        store.open(alice, "Alice", START);
        store.open(bob, "Bob", START);
        long sell = shops.create(alice, "s", "world", 1, 64, 2, "D", "diamond", "Diamond", 4, Money.of(100), true);
        long buy = shops.create(alice, "s", "world", 5, 64, 2, "C", "cobblestone", "Cobblestone", 64, Money.of(30),
                false);
        var selling = shops.get(sell);
        assertEquals("Alice", selling.ownerName());
        assertEquals(List.of(sell), shops.find("diamond", true, 10).stream().map(Shop::id)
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

        // On the map only when the owner says so, and only on the shop's own server.
        assertEquals(List.of(), shops.onMap("s"));
        shops.onMap(sell, true);
        shops.onMap(sell, true);
        shops.onMap(buy, true);
        shops.onMap(buy, false);
        assertEquals(List.of(sell), shops.onMap("s").stream().map(Shop::id).toList());
        assertEquals(true, shops.get(sell).onMap());
        assertEquals(List.of(), shops.onMap("other"));

        shops.delete(sell);
        assertEquals(List.of(), shops.onMap("s"));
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

    @Test
    void crashBetweenMailboxAndInventoryLeavesOneRecoverableParcel() throws Exception {
        var mail = new MarketStore(store);
        mail.migrate();
        mail.send(alice, "diamond", "order");
        UUID node = UUID.randomUUID();
        var d = new DeliveryStore(store, node);
        long id = mail.mail(alice, 1).getFirst().id();
        assertTrue(!d.take(id, bob));
        assertTrue(d.take(id, alice));
        assertTrue(!d.take(id, alice));
        assertEquals(0, mail.mailCount(alice));
        var restarted = new DeliveryStore(store, node);
        var parcel = restarted.pending(alice).getFirst();
        assertEquals("diamond", parcel.item());
        assertTrue(new DeliveryStore(store, UUID.randomUUID()).pending(alice).isEmpty());
        restarted.acknowledge(bob, List.of(parcel.id()));
        assertEquals(1, restarted.pending(alice).size());
        restarted.acknowledge(alice, List.of(parcel.id()));
        restarted.acknowledge(alice, List.of(parcel.id()));
        assertTrue(d.pending(alice).isEmpty());
    }

    @Test
    void tradeOwnershipCommitsWithMoneyEvenWithoutCallback() throws Exception {
        store.open(alice, "Alice", START);
        store.open(bob, "Bob", START);
        UUID node = UUID.randomUUID();
        var d = new DeliveryStore(store, node);
        var item = new DeliveryStore.Parcel(alice, "diamond");
        var items = List.of(item);
        d.deposit(items);
        assertEquals(Status.NOT_ENOUGH, d.exchange(alice, bob, 2000, 0, items));
        assertEquals(items, d.pending(alice));
        assertEquals(Status.OK, d.exchange(alice, bob, 0, 100, items));
        var restarted = new DeliveryStore(store, node);
        assertEquals("diamond", restarted.pending(bob).getFirst().item());
        assertTrue(restarted.pending(alice).isEmpty());
        assertEquals(Status.INVALID, d.exchange(alice, bob, 0, 100, items));
        assertEquals(Money.of(900), store.account(bob).orElseThrow().balance());
        assertEquals(Money.of(1100), store.account(alice).orElseThrow().balance());
    }

    @Test
    void signalFailureCannotReverseCommittedListing() throws Exception {
        var market = new MarketStore(store);
        market.migrate();
        store.open(alice, "Alice", START);
        store.afterMoney(() -> { throw new IllegalStateException("signal unavailable"); });
        var result = market.list(alice, "one", "diamond", "Diamond", 1, Money.of(500), Money.of(5),
                clock.get() + 100_000, "test");
        assertEquals(Status.OK, result.status());
        assertEquals(Money.of(995), store.account(alice).orElseThrow().balance());
        assertEquals(1, market.count(alice));
    }

    @Test
    void slowPaymentSettlesAfterShutdownWithoutReturningTheOfferTwice() throws Exception {
        store.open(alice, "Alice", START);
        store.open(bob, "Bob", START);
        UUID node = UUID.randomUUID();
        var deliveries = new DeliveryStore(store, node);
        var offers = List.of(new DeliveryStore.Parcel(alice, "diamond"), new DeliveryStore.Parcel(bob, "coal"));
        var deposited = new java.util.concurrent.CountDownLatch(1);
        var resume = new java.util.concurrent.CountDownLatch(1);
        try (ExecutorService worker = Executors.newSingleThreadExecutor()) {
            Future<Status> payment = worker.submit(() -> {
                deliveries.deposit(offers);
                deposited.countDown();
                if (!resume.await(15, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("timeout");
                return deliveries.exchange(alice, bob, 0, 300, offers);
            });
            try {
                assertTrue(deposited.await(5, java.util.concurrent.TimeUnit.SECONDS));
                worker.shutdown();
                assertTrue(!payment.isDone());
                assertEquals("diamond", deliveries.pending(alice).getFirst().item());
                assertEquals("coal", deliveries.pending(bob).getFirst().item());
            } finally {
                resume.countDown();
            }
            assertEquals(Status.OK, payment.get(5, java.util.concurrent.TimeUnit.SECONDS));
        }
        var restarted = new DeliveryStore(store, node);
        assertEquals(List.of("coal"), restarted.pending(alice).stream().map(DeliveryStore.Parcel::item).toList());
        assertEquals(List.of("diamond"), restarted.pending(bob).stream().map(DeliveryStore.Parcel::item).toList());
        assertEquals(Money.of(700), store.account(bob).orElseThrow().balance());
        assertEquals(Money.of(1300), store.account(alice).orElseThrow().balance());
    }
}
