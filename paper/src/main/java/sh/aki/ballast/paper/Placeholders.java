package sh.aki.ballast.paper;

import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import sh.aki.ballast.core.Account;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.jobs.Boost;
import sh.aki.ballast.core.jobs.Membership;
import sh.aki.ballast.core.jobs.Quest;
import sh.aki.ballast.core.land.Claim;

/**
 * %ballast_...% for PlaceholderAPI. Scoreboards ask many times a second on the main thread, so answers come from
 * memory: balances and jobs as the plugin keeps them, and what needs the database (ranks, the richest, mail,
 * listings) refreshed every {@link #REFRESH_MILLIS} on the worker. Only loaded when PlaceholderAPI is there.
 */
final class Placeholders extends PlaceholderExpansion implements Listener {

    static final long REFRESH_MILLIS = 30_000;
    private static final int TOP = 10;

    private record Extra(int rank, int mail, int listings) {
    }

    private final BallastPlugin plugin;
    private volatile List<Account> top = List.of();
    private final Map<UUID, Extra> extra = new ConcurrentHashMap<>();
    private volatile Map<UUID, Long> landCounts = Map.of();

    Placeholders(BallastPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "ballast";
    }

    @Override
    public String getAuthor() {
        return "AxAce67";
    }

    @Override
    public String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    /** Reads what comes from the database, for everyone here. Worker thread. */
    void refresh() throws SQLException {
        var store = plugin.accounts().store();
        top = List.copyOf(store.top(TOP));
        for (Player p : List.copyOf(Bukkit.getOnlinePlayers())) {
            refresh(p.getUniqueId());
        }
        extra.keySet().removeIf(id -> Bukkit.getPlayer(id) == null);
        // Land lives on the main thread; counted there, once per refresh rather than on every request.
        Land land = plugin.land();
        if (land != null) {
            Bukkit.getScheduler().runTask(plugin, () -> landCounts = land.all().stream().filter(c -> c.owner() != null)
                    .collect(Collectors.groupingBy(Claim::owner, Collectors.counting())));
        }
    }

    private void refresh(UUID id) throws SQLException {
        Market market = plugin.market();
        extra.put(id, new Extra(plugin.accounts().store().rank(id), market == null ? 0 : market.store().mailCount(id),
                market == null ? 0 : market.store().count(id)));
    }

    /** Someone new here gets their values now rather than at the next refresh. */
    @EventHandler(priority = EventPriority.MONITOR)
    void onJoin(PlayerJoinEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        // After the account is made on join; the worker runs tasks in order.
        plugin.accounts().async(() -> refresh(id), () -> { });
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        String p = params.toLowerCase(Locale.ROOT);
        Accounts a = plugin.accounts();
        if (p.startsWith("top_")) {
            return top(p);
        }
        switch (p) {
            case "currency" -> {
                return a.currency().name();
            }
            case "symbol" -> {
                return a.currency().symbol();
            }
            case "boost" -> {
                return boost();
            }
            default -> {
                // The rest are about a player.
            }
        }
        if (player == null) {
            return "";
        }
        UUID id = player.getUniqueId();
        Extra x = extra.getOrDefault(id, new Extra(0, 0, 0));
        return switch (p) {
            case "balance" -> a.format(balance(id));
            case "balance_short" -> a.currency().formatShort(balance(id));
            case "balance_raw" -> Long.toString(balance(id).amount());
            case "rank" -> x.rank() > 0 ? Integer.toString(x.rank()) : "-";
            case "mail" -> Integer.toString(x.mail());
            case "listings" -> Integer.toString(x.listings());
            case "jobs" -> jobs(id);
            case "quests_done" -> Long.toString(quests(id).stream().filter(q -> !q.weekly() && q.done()).count());
            case "quests_total" -> Long.toString(quests(id).stream().filter(q -> !q.weekly()).count());
            case "land_count" -> Long.toString(landCounts.getOrDefault(id, 0L));
            default -> job(id, p);
        };
    }

    /**
     * From memory only. Players elsewhere (offline, other servers, or here but not loaded yet) show 0 rather than
     * reading the database on the main thread.
     */
    private Money balance(UUID id) {
        return plugin.accounts().cached(id).orElse(Money.ZERO);
    }

    private String top(String p) {
        // top_<n>_name, top_<n>_balance, top_<n>_balance_short
        String[] parts = p.split("_", 3);
        if (parts.length < 3) {
            return null;
        }
        int n;
        try {
            n = Integer.parseInt(parts[1]);
        } catch (NumberFormatException e) {
            return null;
        }
        List<Account> list = top;
        if (n < 1 || n > TOP) {
            return null;
        }
        if (n > list.size()) {
            return parts[2].equals("name") ? "-" : "";
        }
        Account acc = list.get(n - 1);
        return switch (parts[2]) {
            case "name" -> acc.name();
            case "balance" -> plugin.accounts().format(acc.balance());
            case "balance_short" -> plugin.accounts().currency().formatShort(acc.balance());
            default -> null;
        };
    }

    private String jobs(UUID id) {
        JobService jobs = plugin.jobs();
        if (jobs == null) {
            return "";
        }
        String lang = plugin.messages().language(Bukkit.getPlayer(id));
        StringBuilder out = new StringBuilder();
        for (Membership m : jobs.of(id).values()) {
            if (!m.active()) {
                continue;
            }
            jobs.job(m.job()).ifPresent(j -> out.append(out.isEmpty() ? "" : ", ").append(j.name(lang)));
        }
        return out.toString();
    }

    /** job_<id>_level, job_<id>_progress (0-100). */
    private String job(UUID id, String p) {
        JobService jobs = plugin.jobs();
        if (jobs == null || !p.startsWith("job_")) {
            return null;
        }
        int last = p.lastIndexOf('_');
        if (last <= 4) {
            return null;
        }
        String job = p.substring(4, last);
        Membership m = jobs.of(id).get(job);
        return switch (p.substring(last + 1)) {
            case "level" -> m == null ? "0" : Integer.toString(m.level());
            case "progress" -> m == null ? "0"
                    : Long.toString(Math.round(m.progress(jobs.config().leveling()) * 100));
            default -> null;
        };
    }

    private List<Quest> quests(UUID id) {
        Quests q = plugin.quests();
        return q == null ? List.of() : q.held(id);
    }

    private String boost() {
        Boosts b = plugin.boosts();
        if (b == null) {
            return "";
        }
        long now = System.currentTimeMillis();
        return b.current().stream().filter(x -> x.active(now)).map(Boost::multiplier).max(Double::compare)
                .map(m -> "×" + (m == Math.rint(m) ? Long.toString(Math.round(m)) : Double.toString(m))).orElse("");
    }
}
