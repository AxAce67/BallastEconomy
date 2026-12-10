package sh.aki.ballast.paper;

import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import sh.aki.ballast.core.jobs.Job;
import sh.aki.ballast.core.jobs.JobStats;
import sh.aki.ballast.core.market.PriceIndex;
import sh.aki.ballast.core.tuning.Knob;
import sh.aki.ballast.core.tuning.LogEntry;
import sh.aki.ballast.core.tuning.Mode;
import sh.aki.ballast.core.tuning.Reading;
import sh.aki.ballast.core.tuning.Tuner;
import sh.aki.ballast.core.tuning.TuningStore;

/**
 * Keeps this server's copy of the tuning values and, once a day on one server, measures and follows the plan.
 * Values reach every server within a minute; players hear when pay or prices change, admins when something is
 * far from its target or the economy has settled.
 */
final class Tuning {

    /**
     * @param priceTarget how much prices may rise a week (0.01 = 1%) before fees go up
     * @param feeGain how strongly fees follow the difference
     * @param minSales sales the price index must rest on before fees move
     */
    record Settings(int windowDays, long minMinutes, Tuner tuner, double priceTarget, double feeGain, long minSales) {
    }

    private final BallastPlugin plugin;
    private final TuningStore store;
    private volatile Settings settings;
    private volatile Map<String, Knob> knobs = Map.of();
    private boolean loaded;
    private long lastLog;

    Tuning(BallastPlugin plugin, TuningStore store, Settings settings) throws SQLException {
        this.plugin = plugin;
        this.store = store;
        this.settings = settings;
        this.lastLog = store.lastLogId();
    }

    void settings(Settings s) {
        this.settings = s;
    }

    Settings settingsNow() {
        return settings;
    }

    TuningStore store() {
        return store;
    }

    /** The multiplier for a key; 1.0 when it was never set. Any thread. */
    double value(String key) {
        Knob k = knobs.get(key);
        return k == null ? 1.0 : k.value();
    }

    Map<String, Knob> knobs() {
        return knobs;
    }

    // --- Keeping up (worker thread) -------------------------------------------------------------------------

    /** Reads the values again; tells players what changed and admins what the daily run found. */
    void reload() throws SQLException {
        Map<String, Knob> fresh = store.load();
        Map<String, Knob> before = knobs;
        knobs = Map.copyOf(fresh);
        if (loaded) {
            List<String> changed = new ArrayList<>();
            for (Knob k : fresh.values()) {
                Knob old = before.get(k.key());
                double was = old == null ? 1.0 : old.value();
                if (Math.abs(was - k.value()) >= 0.0001) {
                    changed.add(k.key() + ":" + was + ":" + k.value());
                }
            }
            if (!changed.isEmpty()) {
                announce(changed);
            }
        }
        loaded = true;
        List<LogEntry> news = store.after(lastLog, 100);
        for (LogEntry e : news) {
            lastLog = Math.max(lastLog, e.id());
            if (e.kind().equals("DRIFT") || e.kind().equals("SETTLED")) {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.hasPermission("ballast.admin")) {
                        tellAdmin(p, e);
                    }
                }
            }
        }
    }

    private void announce(List<String> changed) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            Messages m = plugin.messages();
            m.send(p, "tune.changed.title");
            for (String c : changed) {
                String[] parts = c.split(":");
                double was = Double.parseDouble(parts[1]);
                double now = Double.parseDouble(parts[2]);
                m.send(p, "tune.changed.line", Placeholder.unparsed("what", label(p, parts[0])),
                        Placeholder.unparsed("change", percent(now / was - 1)));
            }
        }
    }

    private void tellAdmin(Player p, LogEntry e) {
        Messages m = plugin.messages();
        if (e.kind().equals("SETTLED")) {
            m.send(p, "tune.settled");
        } else {
            m.send(p, "tune.drift", Placeholder.unparsed("what", label(p, e.key())),
                    Placeholder.unparsed("reason", describe(p, e.reason())));
        }
    }

    /**
     * A stored reason in the reader's language. Reasons are kept as figures ("drift=-0.33;measured=2250;...") or
     * a word ("approved"), never as sentences.
     */
    String describe(CommandSender to, String reason) {
        return describe(plugin.messages().language(to), reason);
    }

    /** A stored reason in a language. */
    String describe(String lang, String reason) {
        Messages m = plugin.messages();
        Map<String, String> f = new HashMap<>();
        for (String part : reason.split(";")) {
            int eq = part.indexOf('=');
            f.put(eq < 0 ? part : part.substring(0, eq), eq < 0 ? "" : part.substring(eq + 1));
        }
        List<String> out = new ArrayList<>();
        try {
            if (f.containsKey("drift")) {
                out.add(m.raw(lang, "tune.reason.drift").replace("<drift>",
                        percent(Double.parseDouble(f.get("drift")))));
            }
            if (f.containsKey("measured")) {
                out.add(m.raw(lang, "tune.reason.measured")
                        .replace("<measured>", String.format(Locale.ROOT, "%,.0f", Double.parseDouble(f.get("measured"))))
                        .replace("<target>", String.format(Locale.ROOT, "%,.0f", Double.parseDouble(f.get("target"))))
                        .replace("<minutes>", f.get("minutes")));
            }
            if (f.containsKey("prices")) {
                out.add(m.raw(lang, "tune.reason.prices")
                        .replace("<prices>", String.format(Locale.ROOT, "%+.1f%%", Double.parseDouble(f.get("prices"))))
                        .replace("<target>", String.format(Locale.ROOT, "%+.1f%%", Double.parseDouble(f.get("ptarget"))))
                        .replace("<sales>", f.get("sales")));
            }
            if (f.containsKey("rollback")) {
                out.add(m.raw(lang, "tune.reason.rollback").replace("<version>", f.get("rollback")));
            }
        } catch (RuntimeException e) {
            return reason;
        }
        for (String word : List.of("approved", "fixed", "hand", "released", "settled")) {
            if (f.containsKey(word)) {
                out.add(m.raw(lang, "tune.reason." + word));
            }
        }
        return out.isEmpty() ? reason : String.join(", ", out);
    }

    /** A job's name or "land", in the reader's language. */
    String label(CommandSender p, String key) {
        Messages m = plugin.messages();
        return label(m.language(p), key);
    }

    /** A key's name in a language. */
    String label(String lang, String key) {
        Messages m = plugin.messages();
        if (key.startsWith("job.") && plugin.jobs() != null) {
            return plugin.jobs().job(key.substring(4)).map(j -> m.raw(lang, "tune.job")
                    .replace("<job>", j.name(lang))).orElse(key);
        }
        if (key.equals(Tuner.LAND) || key.equals(Tuner.FEES)) {
            return m.raw(lang, "tune." + key);
        }
        return key;
    }

    static String percent(double change) {
        return String.format(Locale.ROOT, "%+.1f%%", change * 100);
    }

    /** Once a day, on whichever server gets there first. */
    void daily() throws SQLException {
        long day = LocalDate.now(ZoneId.systemDefault()).toEpochDay();
        if (store.claimDay(day)) {
            run();
            tellPrices();
        }
    }

    /** Measures and follows the plan now. */
    Tuner.Plan run() throws SQLException {
        Tuner.Plan plan = plan();
        for (Tuner.Change c : plan.changes()) {
            store.set(c.key(), c.after(), Mode.AUTO, "AUTO", c.reason());
        }
        for (Tuner.Drift d : plan.drifts()) {
            store.note(d.key(), d.value(), "DRIFT", String.format(Locale.ROOT, "drift=%.4f;", d.drift()) + d.reason());
        }
        if (plan.settled()) {
            store.note("all", 0, "SETTLED", "settled");
        }
        tellAdmins(plan);
        plugin.getLogger().info("Tuning: " + plan.changes().size() + " values moved, " + plan.drifts().size()
                + " far from target" + (plan.settled() ? ", settled" : "") + ".");
        changed();
        return plan;
    }

    /** Posts the day's changes and drifts to the admins' Discord channel. */
    private void tellAdmins(Tuner.Plan plan) {
        Discord d = plugin.discord();
        if (d == null) {
            return;
        }
        String lang = d.settings().language();
        List<String> lines = new ArrayList<>();
        for (Tuner.Change c : plan.changes()) {
            lines.add(label(lang, c.key()) + String.format(Locale.ROOT, ": ×%.3f → ×%.3f", c.before(), c.after()));
        }
        for (Tuner.Drift x : plan.drifts()) {
            lines.add(label(lang, x.key()) + ": " + plugin.messages().raw(lang, "discord.tuning.drift")
                    .replace("<drift>", percent(x.drift())));
        }
        if (plan.settled()) {
            lines.add(plugin.messages().raw(lang, "tune.reason.settled"));
        }
        d.tuning(lines);
    }

    /** Posts how prices moved over the last week, if by much. Once a day, after the run. */
    private void tellPrices() throws SQLException {
        Discord d = plugin.discord();
        var index = plugin.priceIndex();
        if (d == null || index == null) {
            return;
        }
        long yesterday = index.day(System.currentTimeMillis()) - 1;
        var now = index.update(yesterday);
        var before = index.get(yesterday - 7);
        if (now != null && before != null && now.items() > 0 && before.value() > 0) {
            d.prices(now.value() / before.value() - 1, now.value());
        }
    }

    /** What the measurements say today, without changing anything. */
    Tuner.Plan plan() throws SQLException {
        Settings s = settings;
        List<Reading> readings = readings(s);
        return s.tuner().plan(readings, store.load());
    }

    List<Reading> readings(Settings s) throws SQLException {
        List<Reading> out = new ArrayList<>();
        JobService jobs = plugin.jobs();
        if (jobs != null) {
            List<JobStats> stats = jobs.store().stats(s.windowDays());
            Map<String, Double> planned = new HashMap<>();
            for (Job j : jobs.jobs()) {
                planned.put(j.id(), j.pointsPerHour());
            }
            out.addAll(s.tuner().read(stats, planned, jobs.hourly()));
        }
        PriceIndex index = plugin.priceIndex();
        if (index != null) {
            long yesterday = index.day(System.currentTimeMillis()) - 1;
            // Work them out now if the hourly run hasn't yet (it is idempotent).
            var before = index.update(yesterday - 7);
            var now = index.update(yesterday);
            boolean known = now != null && before != null && now.items() > 0 && before.value() > 0;
            out.add(Tuner.fees(value(Tuner.FEES), known ? now.value() / before.value() - 1 : Double.NaN,
                    s.priceTarget(), s.feeGain(), now == null ? 0 : now.sales(), s.minSales()));
        }
        return out;
    }

    /** Reads the values again here and tells the other servers to. */
    private void changed() throws SQLException {
        reload();
        Signals s = plugin.signals();
        if (s != null) {
            s.send(Signals.TUNING);
        }
    }

    // --- Admin actions (worker thread) ----------------------------------------------------------------------

    /** Lets the rules move every value not set by hand. */
    int auto() throws SQLException {
        int n = 0;
        Map<String, Knob> now = store.load();
        for (Reading r : readings(settings)) {
            Knob k = now.getOrDefault(r.key(), Knob.fresh(r.key()));
            if (k.mode() == Mode.FIXED) {
                store.set(k.key(), k.value(), Mode.AUTO, "MODE", "approved");
                n++;
            }
        }
        changed();
        return n;
    }

    /** Stops automatic tuning and saves the values as a version. */
    long fix(String note) throws SQLException {
        for (Knob k : store.load().values()) {
            if (k.mode() == Mode.AUTO) {
                store.set(k.key(), k.value(), Mode.FIXED, "MODE", "fixed");
            }
        }
        long id = store.saveVersion(note);
        changed();
        return id;
    }

    void setByHand(String key, double value) throws SQLException {
        store.set(key, value, Mode.MANUAL, "ADMIN", "hand");
        changed();
    }

    void release(String key) throws SQLException {
        store.set(key, value(key), Mode.FIXED, "MODE", "released");
        changed();
    }

    boolean rollback(long version) throws SQLException {
        boolean ok = store.restore(version);
        changed();
        return ok;
    }
}
