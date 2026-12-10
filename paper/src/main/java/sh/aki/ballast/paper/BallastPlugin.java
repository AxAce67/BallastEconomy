package sh.aki.ballast.paper;

import com.zaxxer.hikari.HikariDataSource;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import sh.aki.ballast.core.Database;
import sh.aki.ballast.core.EconomyStore;
import sh.aki.ballast.core.jobs.JobStore;
import sh.aki.ballast.core.market.AuctionStore;
import sh.aki.ballast.core.market.MarketStore;
import sh.aki.ballast.core.market.OrderStore;
import sh.aki.ballast.core.land.LandStore;
import sh.aki.ballast.core.tuning.TuningStore;
import sh.aki.ballast.core.shop.ShopStore;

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
    private java.util.concurrent.ScheduledExecutorService housekeeping;
    /** A Placeholders when PlaceholderAPI is there; Object so the class isn't loaded otherwise. */
    private Object placeholders;
    private volatile sh.aki.ballast.core.market.PriceIndex priceIndex;
    private volatile Shops shops;
    private volatile Land land;
    private volatile Tuning tuning;
    private volatile Boosts boosts;
    private volatile Signals signals;
    private volatile sh.aki.ballast.core.web.WebStore webStore;
    private Web web;
    /** Typed as Object so this class loads without BlueMap. */
    private Object landMap;
    private volatile Quests quests;
    private volatile Auctions auctions;
    private volatile Orders orders;
    private Trades trades;
    private Dialogs dialogs;
    private String serverName;
    private volatile Accounts accounts;
    private volatile Messages messages;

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
            serverName = settings.serverName();
            dialogs = new Dialogs(this);
            if (settings.marketEnabled()) {
                MarketStore marketStore = new MarketStore(store);
                marketStore.migrate();
                market = new Market(this, marketStore, settings.market());
                accounts.every(60_000, () -> {
                    try {
                        market.expire();
                    } catch (java.sql.SQLException e) {
                        throw new IllegalStateException("Could not close expired listings", e);
                    }
                });
                if (settings.ordersEnabled()) {
                    OrderStore orderStore = new OrderStore(store, marketStore);
                    orderStore.migrate();
                    orders = new Orders(this, orderStore, settings.orders());
                    accounts.every(60_000, () -> {
                        try {
                            orders.expire();
                        } catch (java.sql.SQLException e) {
                            throw new IllegalStateException("Could not close expired buy orders", e);
                        }
                    });
                }
                if (settings.auctionsEnabled()) {
                    AuctionStore auctionStore = new AuctionStore(store, marketStore);
                    auctionStore.migrate();
                    auctions = new Auctions(this, auctionStore, settings.auctions());
                    accounts.every(10_000, () -> {
                        try {
                            auctions.settle();
                        } catch (java.sql.SQLException e) {
                            throw new IllegalStateException("Could not end auctions", e);
                        }
                    });
                }
                if (!settings.auctionsEnabled()) {
                    // Made anyway, so every server sharing the database works out prices from the same sales.
                    new AuctionStore(store, marketStore).migrate();
                }
                priceIndex = new sh.aki.ballast.core.market.PriceIndex(store, java.time.ZoneId.systemDefault());
                priceIndex.migrate();
                Runnable index = () -> {
                    try {
                        long yesterday = priceIndex.day(System.currentTimeMillis()) - 1;
                        for (long d = yesterday - 13; d <= yesterday; d++) {
                            priceIndex.update(d);
                        }
                    } catch (java.sql.SQLException e) {
                        throw new IllegalStateException("Could not work out the price index", e);
                    }
                };
                accounts.async(index::run, () -> { });
                accounts.every(3_600_000, index);
            }
            if (settings.landEnabled()) {
                LandStore landStore = new LandStore(store);
                landStore.migrate();
                land = new Land(this, landStore, settings.land());
                land.load();
                accounts.every(600_000, () -> {
                    try {
                        land.collect();
                    } catch (java.sql.SQLException e) {
                        throw new IllegalStateException("Could not collect land tax", e);
                    }
                });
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
                accounts.every(60_000, () -> {
                    try {
                        tuning.reload();
                    } catch (java.sql.SQLException e) {
                        throw new IllegalStateException("Could not read tuning values", e);
                    }
                });
                accounts.every(600_000, () -> {
                    try {
                        tuning.daily();
                    } catch (java.sql.SQLException e) {
                        throw new IllegalStateException("Could not run the daily tuning", e);
                    }
                });
            }
            LedgerWatcher watcher = new LedgerWatcher(accounts, this::messages, settings.serverName());
            accounts.every(WATCH_MILLIS, watcher);
            signals = new Signals(this, settings.serverName());
            signals.on(Signals.LEDGER, watcher);
            store.afterMoney(() -> signals.send(Signals.LEDGER));
            if (tuning != null) {
                signals.on(Signals.TUNING, () -> {
                    try {
                        tuning.reload();
                    } catch (java.sql.SQLException e) {
                        throw new IllegalStateException(e);
                    }
                });
            }
            connectSignals();
            webStore = new sh.aki.ballast.core.web.WebStore(store);
            webStore.migrate();
            accounts.every(3_600_000, () -> {
                try {
                    webStore.forget();
                } catch (java.sql.SQLException e) {
                    throw new IllegalStateException(e);
                }
            });
            if (settings.jobs()) {
                if (!new java.io.File(getDataFolder(), "jobs.yml").exists()) {
                    saveResource("jobs.yml", false);
                }
                JobStore jobStore = new JobStore(store, java.time.ZoneId.systemDefault());
                jobStore.migrate();
                jobs = new JobService(this, jobStore, JobsConfig.load(new java.io.File(getDataFolder(), "jobs.yml")),
                        settings.maxJobs(), settings.hourlyIncome());
                sh.aki.ballast.core.jobs.BoostStore boostStore = new sh.aki.ballast.core.jobs.BoostStore(store);
                boostStore.migrate();
                boosts = new Boosts(this, boostStore);
                boosts.reload();
                Boosts b = boosts;
                signals.on(Signals.BOOSTS, () -> {
                    try {
                        b.reload();
                    } catch (java.sql.SQLException e) {
                        throw new IllegalStateException(e);
                    }
                });
                accounts.every(30_000, () -> {
                    try {
                        boosts.reload();
                    } catch (java.sql.SQLException e) {
                        throw new IllegalStateException("Could not read pay events", e);
                    }
                });
                if (getConfig().getBoolean("quests.enabled", true)) {
                    sh.aki.ballast.core.jobs.QuestStore questStore = new sh.aki.ballast.core.jobs.QuestStore(store);
                    questStore.migrate();
                    questStore.forget(java.time.LocalDate.now().toEpochDay() - 14);
                    quests = new Quests(this, jobs, questStore, Quests.Settings.from(getConfig()
                            .getConfigurationSection("quests")));
                }
            }
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Could not start: check storage in config.yml", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        startHousekeeping();
        getServer().getPluginManager().registerEvents(new JoinListener(accounts, jobs, quests, market, getLogger()), this);
        getServer().getPluginManager().registerEvents(new Menu.Clicks(), this);
        death = new DeathListener(this, DeathListener.Settings.of(getConfig()));
        getServer().getPluginManager().registerEvents(death, this);
        // After /reload or a late load, players already here need their accounts too.
        for (Player p : Bukkit.getOnlinePlayers()) {
            accounts.async(() -> {
                accounts.join(p.getUniqueId(), p.getName());
                if (jobs != null) {
                    jobs.load(p.getUniqueId());
                    if (quests != null) {
                        quests.load(p.getUniqueId(), quests.activeJobs(p.getUniqueId()));
                    }
                }
            }, () -> { });
        }
        if (shops != null) {
            getServer().getPluginManager().registerEvents(new ShopListener(this, shops), this);
        }
        if (land != null) {
            getServer().getPluginManager().registerEvents(new LandListener(this, land), this);
            getServer().getScheduler().runTaskTimer(this, land::draw, 20, 10);
            if (getServer().getPluginManager().getPlugin("BlueMap") != null && getConfig().getBoolean("land.bluemap", true)) {
                LandMap map = new LandMap(this, land);
                map.start();
                landMap = map;
                getLogger().info("Showing land on BlueMap.");
            }
        }
        startDiscord();
        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") != null) {
            Placeholders p = new Placeholders(this);
            p.register();
            getServer().getPluginManager().registerEvents(p, this);
            Accounts.SqlTask refresh = p::refresh;
            accounts.async(refresh, () -> { });
            accounts.every(Placeholders.REFRESH_MILLIS, () -> {
                try {
                    p.refresh();
                } catch (java.sql.SQLException e) {
                    throw new IllegalStateException("Could not read values for placeholders", e);
                }
            });
            placeholders = p;
            getLogger().info("Placeholders: %ballast_...% for PlaceholderAPI.");
        }
        trades = new Trades(this);
        getServer().getPluginManager().registerEvents(trades, this);
        if (jobs != null) {
            getServer().getPluginManager().registerEvents(new JobListener(this, jobs), this);
            Bukkit.getScheduler().runTaskTimer(this, jobs::flush, PAY_TICKS, PAY_TICKS);
            Bukkit.getScheduler().runTaskTimer(this, () -> jobs.feedback().tick(), 20, 20);
            if (quests != null) {
                Bukkit.getScheduler().runTaskTimer(this, quests::tick, 1200, 1200);
            }
        }
        if (getConfig().getBoolean("web.enabled", false)) {
            Web.Settings ws = new Web.Settings(true, getConfig().getString("web.bind", "127.0.0.1"),
                    getConfig().getInt("web.port", 8130), getConfig().getString("web.url", ""));
            try {
                web = new Web(this, webStore, ws);
                web.start();
            } catch (java.io.IOException e) {
                getLogger().log(Level.SEVERE, "Could not start the web pages on port " + ws.port(), e);
                web = null;
            }
        }
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            new EconomyCommands(this).register(event.registrar());
            new WebCommand(this).register(event.registrar());
            if (jobs != null) {
                new JobCommands(this).register(event.registrar());
            }
            if (market != null) {
                new MarketCommands(this).register(event.registrar());
            }
            if (shops != null) {
                new ShopCommands(this).register(event.registrar());
            }
            if (land != null) {
                new LandCommands(this, land).register(event.registrar());
            }
            if (auctions != null) {
                new AuctionCommands(this, auctions).register(event.registrar());
            }
            if (orders != null) {
                new OrderCommands(this, orders).register(event.registrar());
            }
            new TradeCommands(this, trades).register(event.registrar());
        });
        if (getServer().getPluginManager().getPlugin("Vault") != null
                || getServer().getPluginManager().getPlugin("VaultUnlocked") != null) {
            getServer().getServicesManager().register(net.milkbowl.vault.economy.Economy.class,
                    new VaultEconomy(this), this, ServicePriority.High);
            getLogger().info("Other plugins can use the money through Vault.");
        }
        getLogger().info("Ballast Economy " + getPluginMeta().getVersion() + " is ready (server "
                + settings.serverName() + ", " + settings.database().dialect().name().toLowerCase(java.util.Locale.ROOT) + ").");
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
        if (landMap instanceof LandMap map) {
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
        if (jobs != null) {
            jobs.flushNow();
            if (quests != null) {
                try {
                    quests.saveAll();
                } catch (java.sql.SQLException e) {
                    getLogger().log(Level.WARNING, "Could not save quest progress", e);
                }
            }
        }
        if (accounts != null) {
            accounts.close();
        }
        if (database != null) {
            database.close();
        }
    }

    /** Reads the currency and messages again. Database settings need a restart. */
    boolean reload() {
        try {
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
            if (shops != null) {
                shops.settings(settings.shops());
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
                jobs.configure(JobsConfig.load(new java.io.File(getDataFolder(), "jobs.yml")), settings.maxJobs(),
                        settings.hourlyIncome());
            }
            return true;
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Could not reload config.yml", e);
            return false;
        }
    }

    Accounts accounts() {
        return accounts;
    }

    sh.aki.ballast.core.web.WebStore webStore() {
        return webStore;
    }

    /** Quick word to other servers. Null before start-up finished. */
    Signals signals() {
        return signals;
    }

    private void connectSignals() {
        String type = getConfig().getString("messaging.type", "auto").toLowerCase(java.util.Locale.ROOT);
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
        java.util.Set<String> tables = new java.util.HashSet<>();
        if (market != null) {
            tables.addAll(java.util.List.of("mail", "listings", "auctions"));
        }
        if (orders != null) {
            tables.add("orders");
        }
        if (boosts != null) {
            tables.add("boosts");
        }
        sh.aki.ballast.core.Housekeeping h = new sh.aki.ballast.core.Housekeeping(accounts.store());
        housekeeping = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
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
        }, 10, 24 * 60, java.util.concurrent.TimeUnit.MINUTES);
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
    Discord discord() {
        return discord;
    }

    /** Null when the market is off. */
    sh.aki.ballast.core.market.PriceIndex priceIndex() {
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
        double x = t == null ? 1.0 : t.value(sh.aki.ballast.core.tuning.Tuner.FEES);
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
