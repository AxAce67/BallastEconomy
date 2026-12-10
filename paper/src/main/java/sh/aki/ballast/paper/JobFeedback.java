package sh.aki.ballast.paper;

import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.jobs.Job;
import sh.aki.ballast.core.jobs.Membership;

/**
 * What players see while working: earnings on the action bar once a second, and a boss bar with the level of
 * the job they last worked in, hidden after a few idle seconds. Main thread only.
 */
final class JobFeedback {

    private static final long BAR_MILLIS = 5_000;

    private final BallastPlugin plugin;
    private final JobService jobs;
    /** Money not shown yet, by player and job; whole amounts are shown, fractions wait. */
    private final Map<UUID, Map<String, Double>> unshown = new HashMap<>();
    private final Map<UUID, Shown> bars = new HashMap<>();

    private static final class Shown {
        final BossBar bar = BossBar.bossBar(Component.empty(), 0, BossBar.Color.GREEN, BossBar.Overlay.PROGRESS);
        long last;
        boolean visible;
    }

    JobFeedback(BallastPlugin plugin, JobService jobs) {
        this.plugin = plugin;
        this.jobs = jobs;
    }

    void earned(Player player, Job job, Membership m, double money) {
        unshown.computeIfAbsent(player.getUniqueId(), k -> new LinkedHashMap<>()).merge(job.id(), money, Double::sum);
        Shown s = bars.computeIfAbsent(player.getUniqueId(), k -> new Shown());
        s.last = System.currentTimeMillis();
        Messages messages = plugin.messages();
        String lang = messages.language(player);
        double progress = m.progress(jobs.config().leveling());
        s.bar.name(messages.get(player, "jobs.bar",
                Placeholder.unparsed("job", job.name(lang)),
                Placeholder.unparsed("level", Integer.toString(m.level())),
                Placeholder.unparsed("percent", Integer.toString((int) Math.floor(progress * 100)))));
        s.bar.progress((float) Math.max(0, Math.min(1, progress)));
        if (!s.visible) {
            player.showBossBar(s.bar);
            s.visible = true;
        }
    }

    void levelUp(Player player, Job job, int level) {
        Messages messages = plugin.messages();
        messages.send(player, "jobs.level-up", Placeholder.unparsed("job", job.name(messages.language(player))),
                Placeholder.unparsed("level", Integer.toString(level)));
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.2f);
    }

    /** Once a second. */
    void tick() {
        Messages messages = plugin.messages();
        Accounts accounts = plugin.accounts();
        for (Iterator<Map.Entry<UUID, Map<String, Double>>> it = unshown.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Map<String, Double>> e = it.next();
            Player player = Bukkit.getPlayer(e.getKey());
            if (player == null) {
                it.remove();
                continue;
            }
            String lang = messages.language(player);
            Component line = Component.empty();
            boolean any = false;
            for (Map.Entry<String, Double> j : e.getValue().entrySet()) {
                long whole = (long) Math.floor(j.getValue() + 1e-6);
                if (whole < 1) {
                    continue;
                }
                j.setValue(j.getValue() - whole);
                String name = jobs.job(j.getKey()).map(job -> job.name(lang)).orElse(j.getKey());
                if (any) {
                    line = line.append(Component.text("   "));
                }
                line = line.append(messages.get(player, "jobs.earned",
                        Placeholder.unparsed("amount", accounts.format(Money.of(whole))),
                        Placeholder.unparsed("job", name)));
                any = true;
            }
            if (any) {
                player.sendActionBar(line);
            }
        }
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, Shown> e : bars.entrySet()) {
            Shown s = e.getValue();
            if (s.visible && now - s.last > BAR_MILLIS) {
                Player player = Bukkit.getPlayer(e.getKey());
                if (player != null) {
                    player.hideBossBar(s.bar);
                }
                s.visible = false;
            }
        }
    }

    void forget(UUID player) {
        unshown.remove(player);
        Shown s = bars.remove(player);
        Player p = Bukkit.getPlayer(player);
        if (s != null && p != null) {
            p.hideBossBar(s.bar);
        }
    }
}
