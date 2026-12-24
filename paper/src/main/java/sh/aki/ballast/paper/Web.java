package sh.aki.ballast.paper;

import com.google.gson.Gson;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import sh.aki.ballast.core.web.WebStore;

/**
 * The web pages: a small HTTP server in the plugin, serving the page and a JSON API under /api. Players sign in
 * with a link from /web in game. Requests are answered on their own threads, reading the shared database, so
 * the game never waits on them and one server can show everything.
 */
final class Web {

    record Settings(boolean enabled, String bind, int port, String url) {

        boolean secure() {
            return url.startsWith("https://");
        }
    }

    static final String COOKIE = "ballast_session";
    static final long TOKEN_MILLIS = 5 * 60_000L;
    static final long SESSION_MILLIS = 7 * 86_400_000L;
    static final long ADMIN_SESSION_MILLIS = 12 * 3_600_000L;
    private static final Map<String, String> TYPES = Map.of("html", "text/html; charset=utf-8",
            "js", "text/javascript; charset=utf-8", "css", "text/css; charset=utf-8", "svg", "image/svg+xml");

    private final BallastPlugin plugin;
    private final WebStore store;
    private final Settings settings;
    private final WebApi api;
    private final Gson gson = new Gson();
    private HttpServer server;
    private ExecutorService threads;

    Web(BallastPlugin plugin, WebStore store, Settings settings) {
        this.plugin = plugin;
        this.store = store;
        this.settings = settings;
        this.api = new WebApi(plugin);
    }

    WebStore store() {
        return store;
    }

    Settings settings() {
        return settings;
    }

    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(settings.bind(), settings.port()), 32);
        threads = Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "Ballast Web");
            t.setDaemon(true);
            return t;
        });
        server.setExecutor(threads);
        server.createContext("/", this::handle);
        server.start();
        plugin.getLogger().info("Web pages on " + settings.bind() + ":" + settings.port() + " (" + settings.url() + ").");
    }

    void stop() {
        if (server != null) {
            server.stop(0);
            threads.shutdownNow();
        }
    }

    private void handle(HttpExchange x) throws IOException {
        try (x) {
            headers(x);
            String path = x.getRequestURI().getPath();
            String method = x.getRequestMethod();
            if (path.equals("/login") && method.equals("GET")) {
                // The page asks who the link is for and lets the player confirm (see login below).
                x.getResponseHeaders().set("Cache-Control", "no-store");
                file(x, "index.html");
            } else if (path.equals("/login/who") && method.equals("GET")) {
                who(x);
            } else if (path.equals("/login") && method.equals("POST")) {
                login(x);
            } else if (path.startsWith("/api/")) {
                api(x, path.substring(5), method);
            } else if (method.equals("GET")) {
                file(x, path.equals("/") ? "index.html" : path.substring(1));
            } else {
                send(x, 405, "text/plain", "Method not allowed".getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            plugin.getLogger().log(Level.WARNING, "Web request failed", e);
            try {
                json(x, 500, Map.of("error", "server"));
            } catch (IOException ignored) {
                // The answer had started already.
            }
        }
    }

    private void headers(HttpExchange x) {
        var h = x.getResponseHeaders();
        h.set("X-Content-Type-Options", "nosniff");
        h.set("Referrer-Policy", "no-referrer");
        h.set("X-Frame-Options", "DENY");
        h.set("Content-Security-Policy", "default-src 'self'; img-src 'self' data:; style-src 'self'; "
                + "script-src 'self'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'");
    }

    // --- Signing in -----------------------------------------------------------------------------------------

    /** Whose link this is, so the page can say "sign in as Alice?" before using it. */
    private void who(HttpExchange x) throws IOException, SQLException {
        x.getResponseHeaders().set("Cache-Control", "no-store");
        WebStore.Session s = store.peek(query(x).get("t"));
        if (s == null) {
            json(x, 404, Map.of("error", "expired"));
            return;
        }
        String name = plugin.accounts().store().account(s.player()).map(a -> a.name()).orElse("?");
        WebStore.Session now = store.session(cookie(x));
        String current = now == null ? "" : plugin.accounts().store().account(now.player()).map(a -> a.name())
                .orElse("?");
        json(x, 200, Map.of("name", name, "current", current));
    }

    /**
     * Uses the link. A POST with our header, which other sites can't send, so nobody can sign a player in as
     * someone else just by getting them to open a link: the page shows whose link it is and they confirm.
     */
    private void login(HttpExchange x) throws IOException, SQLException {
        x.getResponseHeaders().set("Cache-Control", "no-store");
        if (!"1".equals(x.getRequestHeaders().getFirst("X-Ballast"))) {
            json(x, 403, Map.of("error", "header"));
            return;
        }
        String session = store.redeem(query(x).get("t"), SESSION_MILLIS, ADMIN_SESSION_MILLIS);
        if (session == null) {
            json(x, 404, Map.of("error", "expired"));
            return;
        }
        x.getResponseHeaders().add("Set-Cookie", COOKIE + "=" + session + "; Path=/; HttpOnly; SameSite=Strict; Max-Age="
                + SESSION_MILLIS / 1000 + (settings.secure() ? "; Secure" : ""));
        json(x, 200, Map.of("ok", true));
    }

    private String cookie(HttpExchange x) {
        for (String header : x.getRequestHeaders().getOrDefault("Cookie", List.of())) {
            for (String part : header.split(";")) {
                String p = part.trim();
                if (p.startsWith(COOKIE + "=")) {
                    return p.substring(COOKIE.length() + 1);
                }
            }
        }
        return null;
    }

    // --- The API --------------------------------------------------------------------------------------------

    private void api(HttpExchange x, String route, String method) throws Exception {
        x.getResponseHeaders().set("Cache-Control", "no-store");
        boolean post = method.equals("POST");
        if (!post && !method.equals("GET")) {
            json(x, 405, Map.of("error", "method"));
            return;
        }
        // A header no other site's form or link can send, so changes can't be made from elsewhere.
        if (post && !"1".equals(x.getRequestHeaders().getFirst("X-Ballast"))) {
            json(x, 403, Map.of("error", "header"));
            return;
        }
        String raw = cookie(x);
        WebStore.Session s = store.session(raw);
        if (s == null) {
            json(x, 401, Map.of("error", "signin"));
            return;
        }
        Map<String, String> q = query(x);
        if (route.equals("logout") && post) {
            store.end(raw);
            x.getResponseHeaders().add("Set-Cookie", COOKIE + "=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0");
            json(x, 200, Map.of("ok", true));
            return;
        }
        if (route.startsWith("admin") && !s.admin()) {
            json(x, 403, Map.of("error", "admin"));
            return;
        }
        if ((route.startsWith("market/") || route.equals("mail")) && !s.market()) {
            json(x, 403, Map.of("error", "market"));
            return;
        }
        WebApi.Answer a = post ? api.post(s, route, q) : api.get(s, route, q);
        json(x, a.status(), a.body());
    }

    // --- Plumbing -------------------------------------------------------------------------------------------

    private void file(HttpExchange x, String name) throws IOException {
        if (!name.matches("[a-z0-9-]+\\.(html|js|css|svg)")) {
            name = "index.html";
        }
        try (InputStream in = plugin.getResource("web/" + name)) {
            if (in == null) {
                send(x, 404, "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
                return;
            }
            x.getResponseHeaders().set("Cache-Control", "no-cache");
            send(x, 200, TYPES.get(name.substring(name.lastIndexOf('.') + 1)), in.readAllBytes());
        }
    }

    private void json(HttpExchange x, int status, Object body) throws IOException {
        send(x, status, "application/json; charset=utf-8", gson.toJson(body).getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange x, int status, String type, byte[] body) throws IOException {
        x.getResponseHeaders().set("Content-Type", type);
        x.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        try (OutputStream out = x.getResponseBody()) {
            out.write(body);
        }
    }

    static Map<String, String> query(HttpExchange x) {
        Map<String, String> out = new HashMap<>();
        String q = x.getRequestURI().getRawQuery();
        if (q == null) {
            return out;
        }
        for (String pair : q.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                try {
                    out.put(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
                            URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
                } catch (IllegalArgumentException e) {
                    // Not a valid value (a lone "%"): as if it was not there.
                }
            }
        }
        return out;
    }
}
