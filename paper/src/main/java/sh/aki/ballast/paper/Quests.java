package sh.aki.ballast.paper;

import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import sh.aki.ballast.core.Status;
import sh.aki.ballast.core.jobs.ActionType;
import sh.aki.ballast.core.jobs.Job;
import sh.aki.ballast.core.jobs.Membership;
import sh.aki.ballast.core.jobs.Quest;
import sh.aki.ballast.core.jobs.QuestPlanner;
import sh.aki.ballast.core.jobs.QuestStore;
import sh.aki.ballast.core.tuning.Tuner;

/**
 * Daily and weekly quests. A player's quests are made the first time they play in a period, from the jobs they
 * have then, and kept for the rest of it. Progress is counted here and saved every minute; finishing pays at once.
 */
final class Quests {

    record Settings(int dailyCount, double dailyHours, double dailyBonus, int weeklyCount, double weeklyHours,
            double weeklyBonus) {

        static Settings from(ConfigurationSection c) {
            if (c == null) {
                return new Settings(3, 0.25, 0.25, 1, 1.5, 1.5);
            }
            return new Settings(Math.max(0, c.getInt("daily.count", 3)), Math.max(0.01, c.getDouble("daily.hours", 0.25)),
                    Math.max(0, c.getDouble("daily.bonus-hours", 0.25)), Math.max(0, c.getInt("weekly.count", 1)),
                    Math.max(0.01, c.getDouble("weekly.hours", 1.5)), Math.max(0, c.getDouble("weekly.bonus-hours", 1.5)));
        }
    }

    private final BallastPlugin plugin;
    private final JobService jobs;
    private final QuestStore store;
    private volatile Settings settings;
    /** Each player's quests for the current day and week. Changed on the main thread. */
    private final Map<UUID, List<Quest>> held = new ConcurrentHashMap<>();

    /** The quests in memory for a player here (today's and this week's); empty when not loaded. Any thread. */
    List<Quest> held(UUID player) {
        return held.getOrDefault(player, List.of());
    }
    /** Finished and not yet paid. */
    private final Queue<Quest> finished = new ConcurrentLinkedQueue<>();
    private final Set<UUID> dirty = ConcurrentHashMap.newKeySet();

    Quests(BallastPlugin plugin, JobService jobs, QuestStore store, Settings settings) {
        this.plugin = plugin;
        this.jobs = jobs;
        this.store = store;
        this.settings = settings;
    }

    void settings(Settings s) {
        this.settings = s;
    }

    QuestStore store() {
        return store;
    }

    static List<String> periods() {
        long day = LocalDate.now(ZoneId.systemDefault()).toEpochDay();
        return List.of(Quest.day(day), Quest.week(day));
    }

    // --- Loading (worker thread) ----------------------------------------------------------------------------

    /** Reads, or makes, a player's quests for now. {@code active}: their jobs at the moment. */
    void load(UUID player, List<Job> active) throws SQLException {
        List<String> periods = periods();
        List<Quest> have = store.load(player, periods);
        List<Quest> make = new ArrayList<>();
        Settings s = settings;
        if (!active.isEmpty()) {
            if (have.stream().noneMatch(q -> q.period().equals(periods.get(0)))) {
                make.addAll(QuestPlanner.plan(player, periods.get(0), active, s.dailyCount(), s.dailyHours(),
                        s.dailyBonus(), this::moneyPerHour, 0));
            }
            if (have.stream().noneMatch(q -> q.period().equals(periods.get(1)))) {
                make.addAll(QuestPlanner.plan(player, periods.get(1), active, s.weeklyCount(), s.weeklyHours(),
                        s.weeklyBonus(), this::moneyPerHour, 100));
            }
        }
        if (!make.isEmpty()) {
            store.create(make);
            have = store.load(player, periods);
        }
        held.put(player, List.copyOf(have));
    }

    /** Pay for an hour of steady work in a job, tuning included and events not. */
    private double moneyPerHour(Job job) {
        Tuning t = plugin.tuning();
        double tuned = t == null ? 1.0 : t.value(Tuner.jobKey(job.id()));
        return jobs.hourly() * tuned;
    }

    /** Reloads a player who is here (joined a job, or a new day began). Main thread. */
    void refresh(Player p) {
        List<Job> active = activeJobs(p.getUniqueId());
        UUID id = p.getUniqueId();
        plugin.accounts().async(() -> {
            save(id);
            load(id, active);
        }, () -> { });
    }

    List<Job> activeJobs(UUID player) {
        List<Job> out = new ArrayList<>();
        for (Membership m : jobs.of(player).values()) {
            if (m.active()) {
                jobs.job(m.job()).ifPresent(out::add);
            }
        }
        return out;
    }

    /** At a new day, everyone here gets the new quests. Main thread, every minute. */
    void tick() {
        String today = periods().getFirst();
        for (Player p : Bukkit.getOnlinePlayers()) {
            List<Quest> q = held.get(p.getUniqueId());
            if (q != null && q.stream().noneMatch(x -> x.period().equals(today)) && !activeJobs(p.getUniqueId())
                    .isEmpty()) {
                refresh(p);
                Bukkit.getScheduler().runTaskLater(plugin, () -> greet(p), 40);
            }
        }
        plugin.accounts().async(() -> {
            payFinished(true);
            saveAll();
        }, () -> { });
    }

    boolean loaded(UUID player) {
        return held.containsKey(player);
    }

    void forget(UUID player) {
        plugin.accounts().async(() -> {
            save(player);
            held.remove(player);
        }, () -> { });
    }

    private void save(UUID player) throws SQLException {
        if (dirty.remove(player)) {
            List<Quest> q = held.get(player);
            if (q != null) {
                store.progress(q.stream().filter(x -> !x.done()).toList());
            }
        }
    }

    /** Saves everything, finished quests included. */
    void saveAll() throws SQLException {
        for (UUID id : List.copyOf(dirty)) {
            save(id);
        }
        payFinished(false);
    }

    // --- Counting (main thread) -----------------------------------------------------------------------------

    void counted(Player p, Job job, ActionType type, String target, double count) {
        List<Quest> mine = held.get(p.getUniqueId());
        if (mine == null) {
            return;
        }
        List<Quest> next = null;
        for (int i = 0; i < mine.size(); i++) {
            Quest q = mine.get(i);
            if (!q.matches(job.id(), type, target)) {
                continue;
            }
            if (next == null) {
                next = new ArrayList<>(mine);
            }
            int now = q.progress() + (int) Math.max(1, Math.round(count));
            if (now >= q.needed()) {
                next.set(i, q.finished());
                finish(q);
            } else {
                next.set(i, q.withProgress(now));
                if (now * 4 / q.needed() > q.progress() * 4 / q.needed()) {
                    plugin.messages().sendActionBar(p, "quest.progress", Placeholder.component("what",
                            describe(p, q)), Placeholder.unparsed("done", Integer.toString(now)),
                            Placeholder.unparsed("needed", Integer.toString(q.needed())));
                }
            }
        }
        if (next != null) {
            held.put(p.getUniqueId(), List.copyOf(next));
            dirty.add(p.getUniqueId());
        }
    }

    private void finish(Quest q) {
        finished.add(q);
        plugin.accounts().async(() -> payFinished(true), () -> { });
    }

    /** Pays finished quests. One the database did not take stays in the list and is tried again every minute. */
    private void payFinished(boolean tell) throws SQLException {
        for (Quest q : finished) {
            Status s = store.complete(q);
            finished.remove(q);
            if (s == Status.OK) {
                plugin.accounts().refresh(q.player());
                if (tell) {
                    Bukkit.getScheduler().runTask(plugin, () -> done(q));
                }
            }
        }
    }

    private void done(Quest q) {
        Player p = Bukkit.getPlayer(q.player());
        if (p != null) {
            plugin.messages().send(p, q.weekly() ? "quest.done-weekly" : "quest.done",
                    Placeholder.component("what", describe(p, q)),
                    Placeholder.unparsed("reward", plugin.accounts().format(q.reward())));
            p.playSound(Sound.sound(Key.key("entity.player.levelup"), Sound.Source.PLAYER, 0.8f, 1.2f));
        }
    }

    // --- Showing --------------------------------------------------------------------------------------------

    void show(Player p) {
        List<Quest> mine = held.getOrDefault(p.getUniqueId(), List.of());
        Messages m = plugin.messages();
        if (mine.isEmpty()) {
            m.send(p, activeJobs(p.getUniqueId()).isEmpty() ? "quest.no-jobs" : "quest.none");
            return;
        }
        m.send(p, "quest.title-daily");
        for (Quest q : mine) {
            if (!q.weekly()) {
                line(p, q);
            }
        }
        m.send(p, "quest.title-weekly");
        for (Quest q : mine) {
            if (q.weekly()) {
                line(p, q);
            }
        }
    }

    private void line(Player p, Quest q) {
        Messages m = plugin.messages();
        String job = jobs.job(q.job()).map(j -> j.name(m.language(p))).orElse(q.job());
        m.send(p, q.done() ? "quest.line-done" : "quest.line", Placeholder.component("what", describe(p, q)),
                Placeholder.unparsed("job", job), Placeholder.unparsed("done", Integer.toString(q.progress())),
                Placeholder.unparsed("needed", Integer.toString(q.needed())),
                Placeholder.unparsed("bar", bar(q.progress(), q.needed())),
                Placeholder.unparsed("reward", plugin.accounts().format(q.reward())));
    }

    /** Tells a player who has quests left what they are. */
    void greet(Player p) {
        List<Quest> mine = held.getOrDefault(p.getUniqueId(), List.of());
        long left = mine.stream().filter(q -> !q.done()).count();
        if (left > 0) {
            plugin.messages().send(p, "quest.greet", Placeholder.unparsed("count", Long.toString(left)));
        }
    }

    private static String bar(int done, int needed) {
        int full = needed == 0 ? 10 : Math.min(10, done * 10 / needed);
        return "■".repeat(full) + "□".repeat(10 - full);
    }

    /** "Break 40 Stone", in the player's language. */
    Component describe(Player p, Quest q) {
        Messages m = plugin.messages();
        return m.get(p, "quest.action." + q.action().key(), Placeholder.unparsed("count",
                Integer.toString(q.needed())), Placeholder.component("target", target(q.action(), q.target())));
    }

    static Component target(ActionType type, String target) {
        if (target.contains("*")) {
            return Component.text(target.replace("_", " ").replace("*", "…").trim());
        }
        if (type == ActionType.KILL || type == ActionType.BREED || type == ActionType.TAME
                || type == ActionType.SHEAR) {
            EntityType e = Registry.ENTITY_TYPE.get(NamespacedKey.minecraft(target));
            if (e != null) {
                return Component.translatable(e.translationKey());
            }
        }
        Material mat = Material.matchMaterial(target);
        if (mat != null) {
            return Component.translatable(mat.isItem() ? mat.getItemTranslationKey() : mat.getBlockTranslationKey());
        }
        return Component.text(target);
    }
}
