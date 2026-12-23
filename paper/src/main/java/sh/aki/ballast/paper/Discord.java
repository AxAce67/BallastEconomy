package sh.aki.ballast.paper;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import org.bukkit.configuration.file.FileConfiguration;
import sh.aki.ballast.core.Money;

/**
 * Posts what happens in the economy to Discord webhooks: big payments and sales, auctions, land, pay events, and
 * for admins the daily tuning and price moves. Each server posts what happened on it, so nothing is posted twice.
 * Posts go out one at a time from their own thread, waiting when Discord says to slow down.
 */
final class Discord {

    /**
     * @param webhook for everyone; empty for none
     * @param adminWebhook for tuning and prices; empty for none
     * @param minAmount payments, sales, auctions and land deals smaller than this aren't posted
     * @param priceMove how far prices must move in a week to be posted (0.05 = 5%)
     */
    record Settings(String webhook, String adminWebhook, String language, long minAmount, double priceMove,
            boolean payments, boolean market, boolean auctions, boolean land, boolean boosts) {

        static Settings of(FileConfiguration c) {
            String lang = c.getString("discord.language", "en");
            return new Settings(c.getString("discord.webhook", "").trim(),
                    c.getString("discord.admin-webhook", "").trim(), "ja".equals(lang) ? "ja" : "en",
                    Math.max(0, c.getLong("discord.min-amount", 10_000)),
                    Math.max(0, c.getDouble("discord.price-move", 0.05)),
                    c.getBoolean("discord.events.payments", true), c.getBoolean("discord.events.market", true),
                    c.getBoolean("discord.events.auctions", true), c.getBoolean("discord.events.land", true),
                    c.getBoolean("discord.events.boosts", true));
        }

        boolean any() {
            return !webhook.isEmpty() || !adminWebhook.isEmpty();
        }
    }

    /**
     * Only Discord's webhook addresses, so a mistyped setting can't send to some other site. Plain http to this
     * machine is allowed for testing.
     */
    static boolean allowed(String url) {
        if (url.isEmpty()) {
            return true;
        }
        try {
            URI u = URI.create(url);
            String host = String.valueOf(u.getHost());
            if ("http".equals(u.getScheme()) && (host.equals("127.0.0.1") || host.equals("localhost"))) {
                return true;
            }
            return "https".equals(u.getScheme()) && u.getPath() != null && u.getPath().startsWith("/api/webhooks/")
                    && (host.equals("discord.com") || host.endsWith(".discord.com") || host.equals("discordapp.com"));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private record Post(String url, JsonObject body) {
    }

    private static final int ACCENT = 0x2F6FDF;

    private final BallastPlugin plugin;
    private volatile Settings settings;
    private final BlockingQueue<Post> queue = new ArrayBlockingQueue<>(200);
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final Gson gson = new Gson();
    private final Thread sender;
    private volatile boolean running = true;

    Discord(BallastPlugin plugin, Settings settings) {
        this.plugin = plugin;
        this.settings = settings;
        this.sender = new Thread(this::sendAll, "Ballast Discord");
        sender.setDaemon(true);
        sender.start();
    }

    void settings(Settings s) {
        this.settings = s;
    }

    Settings settings() {
        return settings;
    }

    void stop() {
        running = false;
        sender.interrupt();
    }

    // --- What to post (any thread) --------------------------------------------------------------------------

    void payment(String from, String to, Money amount) {
        Settings s = settings;
        if (s.payments() && amount.amount() >= s.minAmount()) {
            post(s.webhook(), "discord.payment", Map.of("from", from, "to", to, "amount", money(amount)));
        }
    }

    void marketSale(String seller, String buyer, String key, String item, int count, Money price) {
        Settings s = settings;
        if (s.market() && price.amount() >= s.minAmount()) {
            post(s.webhook(), "discord.market", Map.of("seller", seller, "buyer", buyer, "item", named(key, item, count, s),
                    "price", money(price)));
        }
    }

    void auction(String seller, String winner, String key, String item, int count, Money price) {
        Settings s = settings;
        if (s.auctions() && price.amount() >= s.minAmount()) {
            post(s.webhook(), "discord.auction", Map.of("seller", seller, "winner", winner, "item", named(key, item, count, s),
                    "price", money(price)));
        }
    }

    private String named(String key, String item, int count, Settings s) {
        return plugin.japaneseNames().of(key, item, s.language()) + " ×" + count;
    }

    void landSale(String seller, String buyer, String land, int width, int length, Money price) {
        Settings s = settings;
        if (s.land() && price.amount() >= s.minAmount()) {
            post(s.webhook(), "discord.land", Map.of("seller", seller, "buyer", buyer, "land", land,
                    "size", width + " × " + length, "price", money(price)));
        }
    }

    void boost(String job, double times, int minutes) {
        Settings s = settings;
        if (s.boosts()) {
            post(s.webhook(), "discord.boost", Map.of("job", job, "times", Boosts.times(times),
                    "minutes", Integer.toString(minutes)));
        }
    }

    /** A test post to each webhook set; how many. */
    int test() {
        Settings s = settings;
        int n = 0;
        for (String url : new String[] {s.webhook(), s.adminWebhook()}) {
            if (!url.isEmpty() && allowed(url)) {
                post(url, "discord.test", Map.of());
                n++;
            }
        }
        return n;
    }

    /** The daily tuning run, for admins: one line per change or drift. */
    void tuning(List<String> lines) {
        Settings s = settings;
        if (!lines.isEmpty()) {
            post(s.adminWebhook(), "discord.tuning", Map.of("lines", String.join("\n", lines)));
        }
    }

    /** Prices over the last week, for admins, when they moved more than the setting. */
    void prices(double weekly, double index) {
        Settings s = settings;
        if (Math.abs(weekly) >= s.priceMove()) {
            post(s.adminWebhook(), "discord.prices", Map.of("change", Tuning.percent(weekly),
                    "index", String.format(Locale.ROOT, "%.1f", index)));
        }
    }

    // --- Sending ----------------------------------------------------------------------------------------------

    private String money(Money m) {
        return plugin.accounts().format(m);
    }

    /** Text from players goes in as plain text: Markdown is escaped and mentions are turned off. */
    static String plain(String s) {
        return s.replaceAll("([\\\\*_~`|>#\\[\\]()-])", "\\\\$1");
    }

    private void post(String url, String key, Map<String, String> values) {
        if (url.isEmpty() || !allowed(url)) {
            return;
        }
        Messages m = plugin.messages();
        String lang = settings.language();
        String title = m.raw(lang, key + ".title");
        String text = m.raw(lang, key);
        for (var e : values.entrySet()) {
            text = text.replace("<" + e.getKey() + ">", plain(e.getValue()));
        }
        JsonObject embed = new JsonObject();
        embed.addProperty("title", title);
        embed.addProperty("description", text);
        embed.addProperty("color", ACCENT);
        embed.addProperty("timestamp", Instant.now().toString());
        JsonObject footer = new JsonObject();
        footer.addProperty("text", plugin.serverName());
        embed.add("footer", footer);
        JsonObject body = new JsonObject();
        JsonArray embeds = new JsonArray();
        embeds.add(embed);
        body.add("embeds", embeds);
        JsonObject mentions = new JsonObject();
        mentions.add("parse", new JsonArray());
        body.add("allowed_mentions", mentions);
        if (!queue.offer(new Post(url, body))) {
            plugin.getLogger().fine("Discord queue full; a post was dropped.");
        }
    }

    private void sendAll() {
        while (running) {
            Post p;
            try {
                p = queue.poll(1, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                return;
            }
            if (p == null) {
                continue;
            }
            for (int attempt = 0; attempt < 3 && running; attempt++) {
                try {
                    HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(p.url()))
                            .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(gson.toJson(p.body()), StandardCharsets.UTF_8))
                            .build(), HttpResponse.BodyHandlers.ofString());
                    if (r.statusCode() == 429) {
                        Thread.sleep(retryAfter(r));
                        continue;
                    }
                    if (r.statusCode() >= 400) {
                        // Never the address: it is a secret.
                        plugin.getLogger().warning("Discord refused a post (HTTP " + r.statusCode() + ").");
                    }
                    break;
                } catch (InterruptedException e) {
                    return;
                } catch (Exception e) {
                    plugin.getLogger().log(Level.FINE, "Could not post to Discord", e);
                    plugin.getLogger().warning("Could not post to Discord: " + e.getClass().getSimpleName());
                    break;
                }
            }
        }
    }

    private long retryAfter(HttpResponse<String> r) {
        try {
            JsonObject o = gson.fromJson(r.body(), JsonObject.class);
            double seconds = o.get("retry_after").getAsDouble();
            return Math.min(60_000, Math.max(100, Math.round(seconds * 1000)));
        } catch (RuntimeException e) {
            return 2_000;
        }
    }
}
