package sh.aki.ballast.paper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.UUID;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import sh.aki.ballast.core.Currency;
import sh.aki.ballast.core.DatabaseSettings;
import sh.aki.ballast.core.Dialect;
import sh.aki.ballast.core.Money;

/** What config.yml says. */
record PluginSettings(String serverName, String language, Currency currency, DatabaseSettings database,
        String tablePrefix, long hourlyIncome, boolean jobs, int maxJobs, Market.Settings market,
        boolean marketEnabled, Auctions.Settings auctions, boolean auctionsEnabled,
        Orders.Settings orders, boolean ordersEnabled, Shops.Settings shops, boolean shopsEnabled,
        Land.Settings land, boolean landEnabled,
        Tuning.Settings tuning, boolean tuningEnabled) {

    private static Tuning.Settings tuningSettings(FileConfiguration c) {
        double step = share(c.getDouble("tuning.max-daily-change", 0.05));
        double settled = share(c.getDouble("tuning.settled", 0.02));
        double warn = share(c.getDouble("tuning.warn-at", 0.15));
        sh.aki.ballast.core.tuning.Rules jobs = new sh.aki.ballast.core.tuning.Rules(step, settled, warn,
                Math.max(0.01, c.getDouble("tuning.jobs.min", 0.25)), Math.max(0.01, c.getDouble("tuning.jobs.max", 4)));
        sh.aki.ballast.core.tuning.Rules land = new sh.aki.ballast.core.tuning.Rules(step, settled, warn,
                Math.max(0.01, c.getDouble("tuning.land.min", 0.5)), Math.max(0.01, c.getDouble("tuning.land.max", 3)));
        sh.aki.ballast.core.tuning.Rules fees = new sh.aki.ballast.core.tuning.Rules(step, settled, warn,
                Math.max(0.01, c.getDouble("tuning.fees.min", 0.5)), Math.max(0.01, c.getDouble("tuning.fees.max", 3)));
        long minMinutes = Math.max(1, c.getLong("tuning.min-minutes", 300));
        return new Tuning.Settings(Math.max(1, c.getInt("tuning.window-days", 14)), minMinutes,
                new sh.aki.ballast.core.tuning.Tuner(jobs, land, fees, minMinutes),
                c.getDouble("tuning.fees.price-target", 0.0), Math.max(0, c.getDouble("tuning.fees.gain", 2)),
                Math.max(1, c.getLong("tuning.fees.min-sales", 30)));
    }

    private static Land.Settings landSettings(FileConfiguration c) {
        int size = Math.max(1, c.getInt("land.standard-size", 32));
        org.bukkit.Material tool = org.bukkit.Material.matchMaterial(c.getString("land.tool", "golden_shovel"));
        return new Land.Settings(java.util.Set.copyOf(c.getStringList("land.worlds")),
                tool == null || !tool.isItem() ? org.bukkit.Material.GOLDEN_SHOVEL : tool,
                Math.max(1, c.getInt("land.min-width", 5)), Math.max(1, c.getLong("land.max-area", 40_000)),
                Math.max(0, c.getInt("land.gap", 5)), Math.max(1, c.getInt("land.max-claims", 5)),
                share(c.getDouble("land.refund", 0.5)), Math.max(0, c.getInt("land.grace-days", 7)),
                new sh.aki.ballast.core.land.LandPricing(Math.max(1, c.getLong("balance.hourly-income", 1000)),
                        (long) size * size, Math.max(0, c.getDouble("land.price-hours", 5)),
                        Math.max(0, c.getDouble("land.tax-hours-per-week", 1)),
                        Math.max(0, c.getDouble("land.extra-tax-per-claim", 0.25))),
                share(c.getDouble("land.sale-fee", 0.05)), Math.max(1, c.getInt("land.max-rent-days", 30)));
    }

    static PluginSettings load(FileConfiguration c, Path folder) throws IOException {
        String server = c.getString("server-name", "").trim();
        if (server.isEmpty()) {
            server = serverId(folder);
        }
        ConfigurationSection money = c.getConfigurationSection("currency");
        Currency currency = new Currency(
                money.getString("name", "円"),
                money.getString("symbol", "¥"),
                money.getString("format", "{symbol}{amount}"),
                Money.of(Math.max(0, money.getLong("starting-balance", 1000))));

        ConfigurationSection s = c.getConfigurationSection("storage");
        Dialect dialect = switch (s.getString("type", "sqlite").toLowerCase(Locale.ROOT)) {
            case "sqlite" -> Dialect.SQLITE;
            case "mysql", "mariadb" -> Dialect.MYSQL;
            case "postgresql", "postgres" -> Dialect.POSTGRESQL;
            default -> throw new IllegalArgumentException("storage.type must be sqlite, mysql or postgresql");
        };
        int port = s.getInt("port", 0);
        if (port == 0) {
            port = dialect == Dialect.POSTGRESQL ? 5432 : 3306;
        }
        DatabaseSettings database = dialect == Dialect.SQLITE
                ? DatabaseSettings.sqlite(folder.resolve("economy.db"))
                : new DatabaseSettings(dialect, null, s.getString("host", "localhost"), port,
                        s.getString("database", "ballast"), s.getString("user", "ballast"),
                        s.getString("password", ""), Math.max(1, s.getInt("pool-size", 4)));
        return new PluginSettings(server, c.getString("language", "auto").toLowerCase(Locale.ROOT), currency,
                database, s.getString("table-prefix", "ballast_"),
                Math.max(0, c.getLong("balance.hourly-income", 1000)),
                c.getBoolean("jobs.enabled", true), Math.max(1, c.getInt("jobs.max-jobs", 3)),
                new Market.Settings(share(c.getDouble("market.listing-fee", 0.01)),
                        share(c.getDouble("market.sales-fee", 0.05)), Math.max(1, c.getInt("market.days", 7)),
                        Math.max(1, c.getInt("market.max-listings", 10))),
                c.getBoolean("market.enabled", true),
                new Auctions.Settings(Math.max(1, c.getInt("market.auctions.default-hours", 24)),
                        Math.max(1, c.getInt("market.auctions.max-hours", 72)),
                        share(c.getDouble("market.auctions.min-increase", 0.05)),
                        Math.max(0, c.getInt("market.auctions.extend-seconds", 60)),
                        Math.max(1, c.getInt("market.auctions.max-auctions", 5))),
                c.getBoolean("market.auctions.enabled", true),
                new Orders.Settings(Math.max(1, c.getInt("market.orders.days", 7)),
                        Math.max(1, c.getInt("market.orders.max-orders", 10))),
                c.getBoolean("market.orders.enabled", true),
                new Shops.Settings(share(c.getDouble("shops.sales-fee", 0)), Math.max(1, c.getInt("shops.max-shops",
                        20)), c.getBoolean("shops.teleport", true)),
                c.getBoolean("shops.enabled", true),
                landSettings(c),
                c.getBoolean("land.enabled", true),
                tuningSettings(c),
                c.getBoolean("tuning.enabled", true));
    }

    private static double share(double v) {
        return Math.max(0, Math.min(1, v));
    }

    /** A name made once for this server and kept, for when server-name is not set. */
    private static String serverId(Path folder) throws IOException {
        Path file = folder.resolve("server-id.txt");
        if (Files.exists(file)) {
            String id = Files.readString(file).trim();
            if (!id.isEmpty()) {
                return id;
            }
        }
        String id = "server-" + UUID.randomUUID().toString().substring(0, 8);
        Files.createDirectories(folder);
        Files.writeString(file, id + "\n");
        return id;
    }
}
