package sh.aki.ballast.paper;

import com.zaxxer.hikari.HikariDataSource;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.io.File;
import java.io.IOException;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import sh.aki.ballast.core.Database;
import sh.aki.ballast.core.EconomyStore;
import sh.aki.ballast.core.Housekeeping;
import sh.aki.ballast.core.jobs.BoostStore;
import sh.aki.ballast.core.jobs.JobStore;
import sh.aki.ballast.core.jobs.QuestStore;
import sh.aki.ballast.core.land.LandStore;
import sh.aki.ballast.core.market.AuctionStore;
import sh.aki.ballast.core.market.MarketStore;
import sh.aki.ballast.core.market.OrderStore;
import sh.aki.ballast.core.market.PriceIndex;
import sh.aki.ballast.core.shop.ShopStore;
import sh.aki.ballast.core.tuning.Tuner;
import sh.aki.ballast.core.tuning.TuningStore;
import sh.aki.ballast.core.web.WebStore;
import sh.aki.ballast.paper.bstats.Metrics;

/** The plugin on each game server. */
public final class BallastPlugin extends JavaPlugin {

    /** How often to look for money that moved on other servers. */
    private static final long WATCH_MILLIS = 2_000;

    /** How often job earnings are paid. */
    private static final long PAY_TICKS = 200;

    private HikariDataSource database;
    private volatile JobService jobs;
    private volatile Market market;
    private DeathListener death;
    private volatile Discord discord;
    private ScheduledExecutorService housekeeping;
    /** A Placeholders when PlaceholderAPI is there; Object so the class isn't loaded otherwise. */
    private Object placeholders;
    private volatile PriceIndex priceIndex;
    private volatile Shops shops;
    private volatile Land land;
    private volatile Tuning tuning;
    private volatile Boosts boosts;
    private volatile Signals signals;
    private volatile WebStore webStore;
    private Web web;
    /** Null when no web map is installed. */
    private volatile WorldMap map;
    private volatile Quests quests;
    private volatile Auctions auctions;
    private volatile Orders orders;
    private Trades trades;
    private Deliveries deliveries;

    Deliveries deliveries() { return deliveries; }
    private Dialogs dialogs;
    private String serverName;
    private volatile Accounts accounts;
    private final Queue<Runnable> handovers = new ConcurrentLinkedQueue<>();
    private volatile Messages messages;
    private final JapaneseNames japaneseNames = new JapaneseNames();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        PluginSettings settings;
        try {
            settings = PluginSettings.load(getConfig(), getDataFolder().toPath());
            messages = Messages.load(this, settings.language());
            database = Database.open(settings.database());
            EconomyStore store = new EconomyStore(database, settings.database().dialect(), settings.tablePrefix(),
                    settings.serverName(), System::currentTimeMillis);
            store.migrate();
            accounts = new Accounts(store, settings.currency(), getLogger());
            deliveries = new Deliveries(this, store);
            serverName = settings.serverName();
            dialogs = new Dialogs(this);
            if (settings.marketEnabled()) {
                startMarket(store, settings);
                if (getConfig().getBoolean("market.japanese-names", true)) {
                    japaneseNames.start(getDataFolder().toPath(), getServer().getMinecraftVersion(), getLogger());
                }
            }
            if (settings.landEnabled()) {
                LandStore landStore = new LandStore(store);
                landStore.migrate();
                land = new Land(this, landStore, settings.land());
                land.load();
                accounts.every(600_000, "collect land tax", land::collect);
            }
            if (settings.shopsEnabled()) {
                ShopStore shopStore = new ShopStore(store);
                shopStore.migrate();
                shops = new Shops(this, shopStore, settings.shops());
            }
            if (settings.tuningEnabled()) {
                TuningStore tuningStore = new TuningStore(store);
                tuningStore.migrate();
                tuning = new Tuning(this, tuningStore, settings.tuning());
                tuning.reload();
                accounts.every(60_000, "read tuning values", tuning::reload);
                accounts.every(600_000, "run the daily tuning", tuning::daily);
            }
            startSignals(store, settings);
            webStore = new WebStore(store);
            webStore.migrate();
            accounts.every(3_600_000, "forget old sign-ins", webStore::forget);
            if (settings.jobs()) {
                startJobs(store, settings);
            }
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Could not start: check storage in config.yml", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        startHousekeeping();
        registerListeners();
        startDiscord();
        startPlaceholders();
        startWeb();
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> registerCommands(event.registrar()));
        if (getServer().getPluginManager().getPlugin("Vault") != null
                || getServer().getPluginManager().getPlugin("VaultUnlocked") != null) {
            getServer().getServicesManager().register(Economy.class,
                    new VaultEconomy(this), this, ServicePriority.High);
            getLogger().info("Other plugins can use the money through Vault.");
        }
        getLogger().info("Ballast Economy " + getPluginMeta().getVersion() + " is ready (server "
                + settings.serverName() + ", " + settings.database().dialect().name().toLowerCase(Locale.ROOT) + ").");
        getServer().getPluginManager().registerEvents(new Updates(this), this);
        new Metrics(this, 36200);
    }

    /** The market, buy orders, auctions and the price index. */
    private void startMarket(EconomyStore store, PluginSettings settings) throws SQLException {
        MarketStore marketStore = new MarketStore(store);
        marketStore.migrate();
        market = new Market(this, marketStore, settings.market());
        accounts.every(60_000, "close expired listings", market::expire);
        if (settings.ordersEnabled()) {
            OrderStore orderStore = new OrderStore(store, marketStore);
            orderStore.migrate();
            orders = new Orders(this, orderStore, settings.orders());
            accounts.every(60_000, "close expired buy orders", orders::expire);
        }
        AuctionStore auctionStore = new AuctionStore(store, marketStore);
        // Made even with auctions off, so every server sharing the database works out prices from the same sales.
        auctionStore.migrate();
        if (settings.auctionsEnabled()) {
            auctions = new Auctions(this, auctionStore, settings.auctions());
            accounts.every(10_000, "end auctions", auctions::settle);
        }
        priceIndex = new PriceIndex(store, ZoneId.systemDefault());
        priceIndex.migrate();
        // The last two weeks, in case a day was missed or sales came in late from another server.
        Accounts.SqlTask index = () -> {
            long yesterday = priceIndex.day(System.currentTimeMillis()) - 1;
            for (long d = yesterday - 13; d <= yesterday; d++) {
                priceIndex.update(d);
            }
        };
        accounts.async(index, () -> { });
        accounts.every(3_600_000, "work out the price index", index);
    }

    /** Hearing about changes on other servers: the ledger watcher, and quick signals over Redis or the proxy. */
    private void startSignals(EconomyStore store, PluginSettings settings) throws SQLException {
        LedgerWatcher watcher = new LedgerWatcher(accounts, this::messages, settings.serverName());
        accounts.every(WATCH_MILLIS, watcher);
        signals = new Signals(this, settings.serverName());
        signals.on(Signals.LEDGER, watcher);
        store.afterMoney(() -> signals.send(Signals.LEDGER));
        if (tuning != null) {
            signals.on(Signals.TUNING, () -> {
                try {
                    tuning.reload();
                } catch (SQLException e) {
                    throw new IllegalStateException(e);
                }
            });
        }
        connectSignals();
    }

    /** Jobs, pay events and quests. After the signals, which pay events listen to. */
    private void startJobs(EconomyStore store, PluginSettings settings) throws Exception {
        File file = new File(getDataFolder(), "jobs.yml");
        if (!file.exists()) {
            saveResource("jobs.yml", false);
        }
        JobStore jobStore = new JobStore(store, ZoneId.systemDefault());
        jobStore.migrate();
        jobs = new JobService(this, jobStore, JobsConfig.load(file), settings.maxJobs(), settings.hourlyIncome());
        BoostStore boostStore = new BoostStore(store);
        boostStore.migrate();
        Boosts b = new Boosts(this, boostStore);
        boosts = b;
        b.reload();
        signals.on(Signals.BOOSTS, () -> {
            try {
                b.reload();
            } catch (SQLException e) {
                throw new IllegalStateException(e);
            }
        });
        accounts.every(30_000, "read pay events", b::reload);
        if (getConfig().getBoolean("quests.enabled", true)) {
            QuestStore questStore = new QuestStore(store);
            questStore.migrate();
            questStore.forget(LocalDate.now().toEpochDay() - 14);
            quests = new Quests(this, jobs, questStore, Quests.Settings.from(getConfig()
                    .getConfigurationSection("quests")));
        }
    }

    private void registerListeners() {
        var pm = getServer().getPluginManager();
        JoinListener joins = new JoinListener(this);
        pm.registerEvents(joins, this);
        // After /reload or a late load, players already here need their accounts too.
        Bukkit.getOnlinePlayers().forEach(joins::arrived);
        Bukkit.getOnlinePlayers().forEach(p -> deliveries.resume(p, false));
        pm.registerEvents(new Menu.Clicks(), this);
        if (dialogs.listener() != null) {
            pm.registerEvents(dialogs.listener(), this);
        }
        death = new DeathListener(this, DeathListener.Settings.of(getConfig()));
        pm.registerEvents(death, this);
        if (shops != null) {
            pm.registerEvents(new ShopListener(this, shops), this);
        }
        if (land != null) {
            LandListener guard = new LandListener(this, land);
            pm.registerEvents(guard, this);
            guard.guardGolems();
            getServer().getScheduler().runTaskTimer(this, land::draw, 20, 10);
        }
        startMap();
        trades = new Trades(this);
        pm.registerEvents(trades, this);
        if (jobs != null) {
            pm.registerEvents(new JobListener(this, jobs), this);
            Bukkit.getScheduler().runTaskTimer(this, jobs::flush, PAY_TICKS, PAY_TICKS);
            Bukkit.getScheduler().runTaskTimer(this, () -> jobs.feedback().tick(), 20, 20);
            if (quests != null) {
                Bukkit.getScheduler().runTaskTimer(this, quests::tick, 1200, 1200);
            }
        }
    }

    /** Land and shops on the web maps that are installed. */
    private void startMap() {
        if (land == null && shops == null) {
            return;
        }
        WorldMap m = new WorldMap(this);
        if (getServer().getPluginManager().isPluginEnabled("BlueMap")) {
            m.add(new BlueMapView(this, m::update), getConfig().getBoolean("land.bluemap", true));
        }
        if (getServer().getPluginManager().isPluginEnabled("FeatherMap")) {
            m.add(new FeatherMapView(this), getConfig().getBoolean("land.feathermap", true));
        }
        if (!m.isEmpty()) {
            m.start();
            map = m;
        }
    }

    /** Whether owners may put their shops on a web map here. */
    boolean shopsOnMap() {
        return map != null && shops != null && shops.settings().map();
    }

    void redrawMap() {
        WorldMap m = map;
        if (m != null) {
            m.update();
        }
    }

    private void startPlaceholders() {
        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") == null) {
            return;
        }
        Placeholders p = new Placeholders(this);
        p.register();
        getServer().getPluginManager().registerEvents(p, this);
        accounts.async(p::refresh, () -> { });
        accounts.every(Placeholders.REFRESH_MILLIS, "read values for placeholders", p::refresh);
        placeholders = p;
        getLogger().info("Placeholders: %ballast_...% for PlaceholderAPI.");
    }

    /** Starts, stops or moves the web pages to match the settings; leaves them alone if nothing about them changed. */
    private void startWeb() {
        Web.Settings ws = new Web.Settings(getConfig().getBoolean("web.enabled", false),
                getConfig().getString("web.bind", "127.0.0.1"), getConfig().getInt("web.port", 8130),
                getConfig().getString("web.url", "").trim());
        if (web != null) {
            if (web.settings().equals(ws)) {
                return;
            }
            web.stop();
            web = null;
        }
        if (!ws.enabled()) {
            return;
        }
        try {
            Web w = new Web(this, webStore, ws);
            w.start();
            web = w;
        } catch (IOException | IllegalArgumentException e) { // the second for a port out of range
            getLogger().warning("The web pages did not start on port " + ws.port() + ": " + e.getMessage());
        }
    }

    /** Whether web pages are turned on here but could not start. */
    boolean webFailed() {
        return web == null && getConfig().getBoolean("web.enabled", false);
    }

    /** The address of the web pages, here or on another server whose address an admin has set; null if there are none. */
    String webUrl() {
        String url = getConfig().getString("web.url", "").trim();
        boolean there = getConfig().getBoolean("web.enabled", false) ? web != null : !url.equals("http://localhost:8130");
        return url.isEmpty() || !there ? null : url;
    }

    private void registerCommands(Commands registrar) {
        new EconomyCommands(this).register(registrar);
        new WebCommand(this).register(registrar);
        if (jobs != null) {
            new JobCommands(this).register(registrar);
        }
        if (market != null) {
            new MarketCommands(this).register(registrar);
        }
        if (shops != null) {
            new ShopCommands(this).register(registrar);
        }
        if (land != null) {
            new LandCommands(this, land).register(registrar);
        }
        if (auctions != null) {
            new AuctionCommands(this, auctions).register(registrar);
        }
        if (orders != null) {
            new OrderCommands(this, orders).register(registrar);
        }
        new TradeCommands(this, trades).register(registrar);
    }

    /**
     * Runs work on the main thread that must not be lost, such as handing over an item that was paid for: if the
     * server stops first, it is done while stopping. Any thread.
     */
    void onMain(Runnable work) {
        handovers.add(work);
        try {
            Bukkit.getScheduler().runTask(this, this::runHandovers);
        } catch (IllegalPluginAccessException e) {
            // Stopping: onDisable runs it.
        }
    }

    private void runHandovers() {
        for (Runnable work = handovers.poll(); work != null; work = handovers.poll()) {
            try {
                work.run();
            } catch (RuntimeException e) {
                getLogger().log(Level.SEVERE, "Could not hand something over", e);
            }
        }
    }

    @Override
    public void onDisable() {
        if (housekeeping != null) {
            housekeeping.shutdownNow();
        }
        if (web != null) {
            web.stop();
        }
        if (signals != null) {
            signals.close();
        }
        if (map != null) {
            map.stop();
        }
        if (trades != null) {
            trades.cancelAll();
        }
        if (placeholders instanceof Placeholders p) {
            p.unregister();
        }
        if (discord != null) {
            discord.stop();
        }
        if (accounts != null) {
            // Everything still waiting is finished first; the rest here is then done on this thread.
            accounts.close();
            runHandovers();
        }
        if (jobs != null) {
            jobs.flushNow();
            if (quests != null) {
                try {
                    quests.saveAll();
                } catch (SQLException e) {
                    getLogger().log(Level.WARNING, "Could not save quest progress", e);
                }
            }
        }
        if (database != null) {
            database.close();
        }
    }

    /** Reads the currency and messages again. Database settings need a restart. */
    boolean reload() {
        try {
            // Read once by itself: Bukkit takes a file with a mistake in it for an empty one, and everything would
            // go back to the defaults.
            saveDefaultConfig();
            new YamlConfiguration().load(new File(getDataFolder(), "config.yml"));
            reloadConfig();
            PluginSettings settings = PluginSettings.load(getConfig(), getDataFolder().toPath());
            messages = Messages.load(this, settings.language());
            accounts.currency(settings.currency());
            if (market != null) {
                market.settings(settings.market());
            }
            if (death != null) {
                death.settings(DeathListener.Settings.of(getConfig()));
            }
            startDiscord();
            startWeb();
            if (shops != null) {
                shops.settings(settings.shops());
                redrawMap();
            }
            if (land != null) {
                land.settings(settings.land());
            }
            if (tuning != null) {
                tuning.settings(settings.tuning());
            }
            if (quests != null) {
                quests.settings(Quests.Settings.from(getConfig().getConfigurationSection("quests")));
            }
            if (auctions != null) {
                auctions.settings(settings.auctions());
            }
            if (orders != null) {
                orders.settings(settings.orders());
            }
            if (jobs != null) {
                jobs.configure(JobsConfig.load(new File(getDataFolder(), "jobs.yml")), settings.maxJobs(),
                        settings.hourlyIncome());
            }
            return true;
        } catch (InvalidConfigurationException e) {
            getLogger().warning("Settings not reloaded: " + e.getMessage());
            return false;
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Could not reload config.yml", e);
            return false;
        }
    }

    Accounts accounts() {
        return accounts;
    }

    WebStore webStore() {
        return webStore;
    }

    /** Quick word to other servers. Null before start-up finished. */
    Signals signals() {
        return signals;
    }

    private void connectSignals() {
        String type = getConfig().getString("messaging.type", "auto").toLowerCase(Locale.ROOT);
        String host = getConfig().getString("messaging.redis.host", "").trim();
        if (type.equals("redis") || type.equals("auto") && !host.isEmpty()) {
            try {
                signals.link(new Signals.Redis(this, signals, host.isEmpty() ? "127.0.0.1" : host,
                        getConfig().getInt("messaging.redis.port", 6379),
                        getConfig().getString("messaging.redis.password", ""),
                        getConfig().getString("messaging.redis.channel", "ballast")));
                getLogger().info("Telling other servers about changes through Redis.");
                return;
            } catch (RuntimeException e) {
                getLogger().warning("Could not reach Redis (" + e.getMessage() + "); other servers will hear through "
                        + (type.equals("redis") ? "the database" : "the proxy") + " instead.");
                if (type.equals("redis")) {
                    return;
                }
            }
        }
        if (type.equals("auto") || type.equals("proxy")) {
            signals.link(new Signals.Proxy(this, signals));
        }
    }

    /** Null when jobs are off. */
    JobService jobs() {
        return jobs;
    }

    /**
     * Deletes old rows once a day, on its own thread so payments never queue behind it. The first run is ten
     * minutes after start, away from the busy start-up.
     */
    private void startHousekeeping() {
        Set<String> tables = new HashSet<>();
        if (market != null) {
            tables.addAll(List.of("mail", "listings", "auctions"));
        }
        if (orders != null) {
            tables.add("orders");
        }
        if (boosts != null) {
            tables.add("boosts");
        }
        Housekeeping h = new Housekeeping(accounts.store());
        housekeeping = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "Ballast housekeeping");
            t.setDaemon(true);
            return t;
        });
        housekeeping.scheduleWithFixedDelay(() -> {
            try {
                var gone = h.run(System.currentTimeMillis(), tables, getConfig().getInt("storage.history-days", 0));
                if (!gone.isEmpty()) {
                    getLogger().info("Housekeeping: deleted old rows " + gone);
                }
            } catch (Exception e) {
                getLogger().log(Level.WARNING, "Housekeeping failed; it will try again tomorrow", e);
            }
        }, 10, 24 * 60, TimeUnit.MINUTES);
    }

    /** Starts posting to Discord, or takes new settings; on start and reload. */
    private void startDiscord() {
        Discord.Settings s = Discord.Settings.of(getConfig());
        for (String url : new String[] {s.webhook(), s.adminWebhook()}) {
            if (!Discord.allowed(url)) {
                // The address itself is a secret, so it isn't printed.
                getLogger().warning("A discord webhook in config.yml is not a Discord webhook address; it is ignored.");
            }
        }
        if (discord != null) {
            discord.settings(s);
        } else if (s.any()) {
            discord = new Discord(this, s);
            getLogger().info("Posting to Discord.");
        }
    }

    /** Null when no webhook is set. */
    JapaneseNames japaneseNames() {
        return japaneseNames;
    }

    Discord discord() {
        return discord;
    }

    /** Null when the market is off. */
    PriceIndex priceIndex() {
        return priceIndex;
    }

    Market market() {
        return market;
    }

    /** Null when auctions are off. */
    Auctions auctions() {
        return auctions;
    }

    /** Null when buy orders are off. */
    Orders orders() {
        return orders;
    }

    /** Null when jobs are off. */
    Boosts boosts() {
        return boosts;
    }

    /** Null when jobs or quests are off. */
    Quests quests() {
        return quests;
    }

    /**
     * A fee share as it is now: the configured share times the tuned fee multiplier, at most 90%. Any thread.
     */
    double fee(double configured) {
        Tuning t = tuning;
        double x = t == null ? 1.0 : t.value(Tuner.FEES);
        return Math.min(0.9, configured * x);
    }

    /** Null when tuning is off. */
    Tuning tuning() {
        return tuning;
    }

    /** Null when land is off. */
    Land land() {
        return land;
    }

    /** Null when shops are off. */
    Shops shops() {
        return shops;
    }

    Dialogs dialogs() {
        return dialogs;
    }

    String serverName() {
        return serverName;
    }

    Messages messages() {
        return messages;
    }
}
