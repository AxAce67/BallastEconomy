package sh.aki.ballast.paper;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import sh.aki.ballast.core.Account;
import sh.aki.ballast.core.EconomyStore;
import sh.aki.ballast.core.LedgerEntry;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.jobs.Job;
import sh.aki.ballast.core.jobs.Membership;
import sh.aki.ballast.core.jobs.Quest;
import sh.aki.ballast.core.land.Claim;
import sh.aki.ballast.core.land.Plot;
import sh.aki.ballast.core.land.Sale;
import sh.aki.ballast.core.market.Listing;
import sh.aki.ballast.core.market.MarketStore;
import sh.aki.ballast.core.market.PriceHistory;
import sh.aki.ballast.core.tuning.Flows;
import sh.aki.ballast.core.tuning.Knob;
import sh.aki.ballast.core.tuning.LogEntry;
import sh.aki.ballast.core.tuning.Reading;
import sh.aki.ballast.core.tuning.Version;
import sh.aki.ballast.core.web.WebStore;

/** What the web pages ask for. Plain maps and lists, turned into JSON by the server. Request threads. */
final class WebApi {

    record Answer(int status, Object body) {
        static Answer ok(Object body) {
            return new Answer(200, body);
        }

        static Answer missing() {
            return new Answer(404, Map.of("error", "missing"));
        }
    }

    private final BallastPlugin plugin;

    WebApi(BallastPlugin plugin) {
        this.plugin = plugin;
    }

    private EconomyStore economy() {
        return plugin.accounts().store();
    }

    private static String lang(Map<String, String> q) {
        return "ja".equals(q.get("lang")) ? "ja" : "en";
    }

    private Map<String, Object> money(Money m) {
        return Map.of("amount", m.amount(), "text", plugin.accounts().format(m));
    }

    private Map<String, Object> money(long amount) {
        return money(Money.of(Math.max(0, amount)));
    }

    Answer get(WebStore.Session s, String route, Map<String, String> q) throws SQLException {
        return switch (route) {
            case "me" -> Answer.ok(me(s, lang(q)));
            case "history" -> Answer.ok(history(s.player()));
            case "market" -> Answer.ok(market(q));
            case "prices" -> Answer.ok(prices(q.getOrDefault("key", "")));
            case "land" -> Answer.ok(land(s.player()));
            case "top" -> Answer.ok(top());
            case "admin" -> Answer.ok(admin(lang(q)));
            default -> Answer.missing();
        };
    }

    Answer post(WebStore.Session s, String route, Map<String, String> q) throws SQLException {
        Tuning t = plugin.tuning();
        if (t == null || !route.startsWith("admin/")) {
            return Answer.missing();
        }
        Account who = economy().account(s.player()).orElse(null);
        String by = who == null ? s.player().toString() : who.name();
        return switch (route) {
            case "admin/auto" -> Answer.ok(Map.of("moved", t.auto()));
            case "admin/fix" -> Answer.ok(Map.of("version", t.fix("fixed on the web by " + by)));
            case "admin/rollback" -> {
                long id;
                try {
                    id = Long.parseLong(q.getOrDefault("id", ""));
                } catch (NumberFormatException e) {
                    yield new Answer(400, Map.of("error", "id"));
                }
                yield t.rollback(id) ? Answer.ok(Map.of("version", id)) : Answer.missing();
            }
            default -> Answer.missing();
        };
    }

    // --- The player -----------------------------------------------------------------------------------------

    private Map<String, Object> me(WebStore.Session s, String lang) throws SQLException {
        Map<String, Object> out = new LinkedHashMap<>();
        Optional<Account> a = economy().account(s.player());
        out.put("name", a.map(Account::name).orElse("?"));
        out.put("id", s.player().toString());
        out.put("balance", money(a.map(Account::balance).orElse(Money.ZERO)));
        out.put("admin", s.admin());
        out.put("currency", plugin.accounts().currency().name());
        JobService jobs = plugin.jobs();
        List<Map<String, Object>> jobList = new ArrayList<>();
        if (jobs != null) {
            for (Membership m : jobs.store().load(s.player()).values()) {
                Optional<Job> j = jobs.job(m.job());
                if (j.isEmpty()) {
                    continue;
                }
                jobList.add(Map.of("id", m.job(), "name", j.get().name(lang), "level", m.level(), "active", m.active(),
                        "progress", m.progress(jobs.config().leveling()), "icon", j.get().icon()));
            }
        }
        out.put("jobs", jobList);
        List<Map<String, Object>> quests = new ArrayList<>();
        Quests qs = plugin.quests();
        if (qs != null) {
            Messages msg = plugin.messages();
            for (Quest q : qs.store().load(s.player(), Quests.periods())) {
                String text = msg.raw(lang, "quest.action." + q.action().key())
                        .replace("<count>", Integer.toString(q.needed()))
                        .replace("<target>", pretty(q.target()));
                quests.add(Map.of("text", text, "weekly", q.weekly(), "done", q.done(), "progress", q.progress(),
                        "needed", q.needed(), "reward", money(q.reward()),
                        "job", jobs == null ? q.job() : jobs.job(q.job()).map(j -> j.name(lang)).orElse(q.job())));
            }
        }
        out.put("quests", quests);
        Boosts b = plugin.boosts();
        List<Map<String, Object>> events = new ArrayList<>();
        if (b != null) {
            long now = System.currentTimeMillis();
            for (var x : b.current()) {
                events.add(Map.of("job", x.job() == null ? "" : jobs == null ? x.job()
                        : jobs.job(x.job()).map(j -> j.name(lang)).orElse(x.job()),
                        "multiplier", x.multiplier(), "starts", x.starts(), "ends", x.ends(), "on", x.active(now)));
            }
        }
        out.put("events", events);
        return out;
    }

    /** "coarse_dirt" as "Coarse Dirt"; patterns as they are. */
    static String pretty(String key) {
        if (key.contains("*")) {
            return key.replace("_", " ").replace("*", "…").trim();
        }
        StringBuilder b = new StringBuilder();
        for (String w : key.split("_")) {
            if (!w.isEmpty()) {
                b.append(b.isEmpty() ? "" : " ").append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
            }
        }
        return b.toString();
    }

    private List<Map<String, Object>> history(UUID player) throws SQLException {
        List<LedgerEntry> entries = economy().history(player, 100);
        Map<UUID, String> names = new HashMap<>();
        List<Map<String, Object>> out = new ArrayList<>();
        for (LedgerEntry e : entries) {
            boolean in = player.equals(e.payee());
            UUID other = in ? e.payer() : e.payee();
            String otherName = "";
            if (other != null) {
                otherName = names.computeIfAbsent(other, id -> {
                    try {
                        return economy().account(id).map(Account::name).orElse("?");
                    } catch (SQLException ex) {
                        return "?";
                    }
                });
            }
            out.add(Map.of("at", e.at(), "in", in, "amount", money(e.amount()), "reason", e.reason().name(),
                    "other", otherName, "note", e.note() == null ? "" : e.note(), "server", e.server()));
        }
        return out;
    }

    private Map<String, Object> market(Map<String, String> q) throws SQLException {
        Market m = plugin.market();
        if (m == null) {
            return Map.of("listings", List.of(), "off", true);
        }
        int page = 0;
        try {
            page = Math.max(0, Math.min(1000, Integer.parseInt(q.getOrDefault("page", "0"))));
        } catch (NumberFormatException ignored) {
            // First page.
        }
        String search = q.getOrDefault("q", "").trim();
        if (search.length() > 40) {
            search = search.substring(0, 40);
        }
        MarketStore.Sort sort = "cheapest".equals(q.get("sort")) ? MarketStore.Sort.CHEAPEST : MarketStore.Sort.NEWEST;
        List<Listing> list = m.store().browse(null, search.isEmpty() ? null : search, sort, page * 30, 31);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Listing l : list.subList(0, Math.min(30, list.size()))) {
            out.add(Map.of("id", l.id(), "name", l.name(), "key", l.key(), "amount", l.amount(),
                    "price", money(l.price()), "unit", money(Math.round((double) l.price().amount() / l.amount())),
                    "seller", String.valueOf(l.sellerName()), "expires", l.expires()));
        }
        return Map.of("listings", out, "more", list.size() > 30, "page", page);
    }

    private Map<String, Object> prices(String key) throws SQLException {
        if (!key.matches("[a-z0-9_:.\\-]{1,64}")) {
            return Map.of("days", List.of());
        }
        PriceHistory h = new PriceHistory(economy(), java.time.ZoneId.systemDefault());
        List<Map<String, Object>> days = new ArrayList<>();
        for (PriceHistory.Point p : h.history(key, 30, 1)) {
            days.add(Map.of("from", p.from().toString(), "sold", p.sold(),
                    "unit", p.sold() == 0 ? 0 : Math.round(p.unit()), "money", p.money()));
        }
        return Map.of("days", days);
    }

    private Map<String, Object> land(UUID player) throws SQLException {
        Land land = plugin.land();
        if (land == null) {
            return Map.of("off", true);
        }
        long now = System.currentTimeMillis();
        List<Map<String, Object>> owned = new ArrayList<>();
        for (Claim c : land.store().owned(player)) {
            owned.add(claim(c, land, now));
        }
        List<Map<String, Object>> rented = new ArrayList<>();
        for (Plot p : land.trade().rentedBy(player)) {
            if (p.rented(now)) {
                rented.add(Map.of("name", p.name(), "world", p.world(), "x", p.minX(), "y", p.minY(), "z", p.minZ(),
                        "rent", money(p.rent()), "until", p.paidUntil()));
            }
        }
        List<Map<String, Object>> sales = new ArrayList<>();
        for (Sale s : land.trade().forSale(50)) {
            Map<String, Object> c = claim(s.claim(), land, now);
            c.put("price", money(s.price()));
            sales.add(c);
        }
        return Map.of("owned", owned, "rented", rented, "forSale", sales);
    }

    private Map<String, Object> claim(Claim c, Land land, long now) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.id());
        m.put("name", c.name());
        m.put("owner", c.serverRun() ? "" : String.valueOf(c.ownerName()));
        m.put("server", c.server());
        m.put("world", c.box().world());
        m.put("x", (c.box().minX() + c.box().maxX()) / 2);
        m.put("z", (c.box().minZ() + c.box().maxZ()) / 2);
        m.put("width", c.box().width());
        m.put("length", c.box().length());
        m.put("paidUntil", c.paidUntil());
        m.put("overdue", !c.serverRun() && c.paidUntil() <= now);
        if (c.server().equals(plugin.serverName())) {
            m.put("plots", land.plots(c.id()).size());
        }
        return m;
    }

    private List<Map<String, Object>> top() throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Account a : economy().top(10)) {
            out.add(Map.of("name", a.name(), "balance", money(a.balance())));
        }
        return out;
    }

    // --- Admin ----------------------------------------------------------------------------------------------

    private Map<String, Object> admin(String lang) throws SQLException {
        Map<String, Object> out = new LinkedHashMap<>();
        Tuning t = plugin.tuning();
        out.put("tuning", t != null);
        if (t != null) {
            Map<String, Knob> knobs = t.store().load();
            List<Map<String, Object>> readings = new ArrayList<>();
            for (Reading r : t.readings(t.settingsNow())) {
                Knob k = knobs.getOrDefault(r.key(), Knob.fresh(r.key()));
                readings.add(Map.of("key", r.key(), "label", label(r.key(), lang), "value", k.value(),
                        "mode", k.mode().name(), "measured", r.measured(), "target", r.target(),
                        "minutes", r.minutes(), "enough", r.enough(),
                        "drift", r.enough() ? r.desired() / k.value() - 1 : 0, "money", r.key().equals("land")));
            }
            out.put("readings", readings);
            out.put("windowDays", t.settingsNow().windowDays());
            out.put("minMinutes", t.settingsNow().minMinutes());
            List<Map<String, Object>> log = new ArrayList<>();
            for (LogEntry e : t.store().log(30)) {
                log.add(Map.of("at", e.at(), "key", e.key(), "label", label(e.key(), lang), "kind", e.kind(),
                        "before", e.before(), "after", e.after(),
                        "reason", t.describe(lang, e.reason())));
            }
            out.put("log", log);
            List<Map<String, Object>> versions = new ArrayList<>();
            for (Version v : t.store().versions(10)) {
                versions.add(Map.of("id", v.id(), "at", v.at(), "note", v.note(), "values", v.values()));
            }
            out.put("versions", versions);
            Flows f = t.store().flows(System.currentTimeMillis() - 7 * 86_400_000L);
            Map<String, Long> in = new LinkedHashMap<>();
            f.in().forEach((r, v) -> in.put(r.name(), v));
            Map<String, Long> outs = new LinkedHashMap<>();
            f.out().forEach((r, v) -> outs.put(r.name(), v));
            out.put("flows", Map.of("in", in, "out", outs, "supply", money(f.supply()), "accounts", f.accounts(),
                    "net", f.totalIn() - f.totalOut()));
        }
        return out;
    }

    private String label(String key, String lang) {
        Messages m = plugin.messages();
        if (key.startsWith("job.") && plugin.jobs() != null) {
            return plugin.jobs().job(key.substring(4)).map(j -> m.raw(lang, "tune.job").replace("<job>", j.name(lang)))
                    .orElse(key);
        }
        return key.equals("land") ? m.raw(lang, "tune.land") : key;
    }
}
