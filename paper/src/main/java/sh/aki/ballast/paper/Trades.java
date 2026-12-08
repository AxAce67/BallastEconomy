package sh.aki.ballast.paper;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

/** Trade requests and the trades in progress on this server. Main thread only. */
final class Trades implements Listener {

    private static final long REQUEST_MILLIS = 60_000;

    private record Request(UUID from, long at) {
    }

    private final BallastPlugin plugin;
    /** Requests by the player asked. */
    private final Map<UUID, Request> requests = new HashMap<>();
    private final Map<UUID, TradeSession> sessions = new HashMap<>();

    Trades(BallastPlugin plugin) {
        this.plugin = plugin;
    }

    void request(Player from, Player to) {
        Messages m = plugin.messages();
        if (from.equals(to)) {
            m.send(from, "trade.self");
            return;
        }
        if (sessions.containsKey(from.getUniqueId()) || sessions.containsKey(to.getUniqueId())) {
            m.send(from, "trade.busy");
            return;
        }
        Request back = requests.get(from.getUniqueId());
        if (back != null && back.from().equals(to.getUniqueId()) && fresh(back)) {
            // They asked us first: asking back accepts.
            accept(from, to.getName());
            return;
        }
        requests.put(to.getUniqueId(), new Request(from.getUniqueId(), System.currentTimeMillis()));
        m.send(from, "trade.sent", Placeholder.unparsed("player", to.getName()));
        to.sendMessage(m.get(to, "trade.asked", Placeholder.unparsed("player", from.getName()))
                .clickEvent(ClickEvent.runCommand("/trade accept " + from.getName())));
    }

    void accept(Player player, String fromName) {
        Messages m = plugin.messages();
        Request r = requests.get(player.getUniqueId());
        Player from = r == null ? null : plugin.getServer().getPlayer(r.from());
        if (r == null || !fresh(r) || from == null || (fromName != null && !from.getName().equalsIgnoreCase(fromName))) {
            m.send(player, "trade.no-request");
            return;
        }
        requests.remove(player.getUniqueId());
        if (sessions.containsKey(from.getUniqueId()) || sessions.containsKey(player.getUniqueId())) {
            m.send(player, "trade.busy");
            return;
        }
        TradeSession session = new TradeSession(plugin, this, from, player);
        sessions.put(from.getUniqueId(), session);
        sessions.put(player.getUniqueId(), session);
        session.open();
    }

    void deny(Player player) {
        Request r = requests.remove(player.getUniqueId());
        if (r != null) {
            Player from = plugin.getServer().getPlayer(r.from());
            if (from != null) {
                plugin.messages().send(from, "trade.denied", Placeholder.unparsed("player", player.getName()));
            }
        }
    }

    void ended(TradeSession session) {
        sessions.values().removeIf(s -> s == session);
    }

    /** Cancels every trade, giving items back. On shutdown. */
    void cancelAll() {
        for (TradeSession s : sessions.values().stream().distinct().toList()) {
            s.cancel(null);
        }
    }

    @EventHandler
    void onQuit(PlayerQuitEvent event) {
        requests.remove(event.getPlayer().getUniqueId());
        TradeSession s = sessions.get(event.getPlayer().getUniqueId());
        if (s != null) {
            s.cancel(event.getPlayer());
        }
    }

    private static boolean fresh(Request r) {
        return System.currentTimeMillis() - r.at() < REQUEST_MILLIS;
    }
}
