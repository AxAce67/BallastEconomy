package sh.aki.ballast.paper;

import de.bluecolored.bluemap.api.BlueMapAPI;
import de.bluecolored.bluemap.api.BlueMapMap;
import de.bluecolored.bluemap.api.markers.MarkerSet;
import de.bluecolored.bluemap.api.markers.ShapeMarker;
import de.bluecolored.bluemap.api.math.Color;
import de.bluecolored.bluemap.api.math.Shape;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.World;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.land.Claim;
import sh.aki.ballast.core.land.Plot;
import sh.aki.ballast.core.land.Sale;

/**
 * Draws this server's land on BlueMap: who owns it, plots to rent and land for sale. Only made when BlueMap is
 * installed, so nothing else touches BlueMap's classes. Redrawn every minute; BlueMap forgets markers when it
 * reloads, so they are drawn again whenever it starts.
 */
final class LandMap {

    private static final String SET = "ballast-land";
    private static final Color PLAYER = new Color(0x2f6fdf, 1f);
    private static final Color PLAYER_FILL = new Color(0x2f6fdf, 0.15f);
    private static final Color SERVER = new Color(0xd9a400, 1f);
    private static final Color SERVER_FILL = new Color(0xd9a400, 0.12f);
    private static final Color SALE = new Color(0xe0563b, 1f);
    private static final Color SALE_FILL = new Color(0xe0563b, 0.2f);

    private final BallastPlugin plugin;
    private final Land land;
    private final Consumer<BlueMapAPI> enabled = this::enabled;
    private final Consumer<BlueMapAPI> disabled = api -> this.api = null;
    private volatile BlueMapAPI api;

    LandMap(BallastPlugin plugin, Land land) {
        this.plugin = plugin;
        this.land = land;
    }

    void start() {
        BlueMapAPI.onEnable(enabled);
        BlueMapAPI.onDisable(disabled);
        Bukkit.getScheduler().runTaskTimer(plugin, this::update, 1200, 1200);
    }

    void stop() {
        BlueMapAPI.unregisterListener(enabled);
        BlueMapAPI.unregisterListener(disabled);
    }

    private void enabled(BlueMapAPI a) {
        this.api = a;
        Bukkit.getScheduler().runTask(plugin, this::update);
    }

    /** Reads what is for sale, then draws. Main thread. */
    void update() {
        if (api == null) {
            return;
        }
        plugin.accounts().async(() -> {
            List<Sale> sales = land.trade().forSale(1000);
            Map<Long, Money> prices = new HashMap<>();
            for (Sale s : sales) {
                prices.put(s.claim().id(), s.price());
            }
            Bukkit.getScheduler().runTask(plugin, () -> draw(prices));
        }, () -> { });
    }

    private void draw(Map<Long, Money> prices) {
        BlueMapAPI a = api;
        if (a == null) {
            return;
        }
        Messages m = plugin.messages();
        String lang = m.language(Bukkit.getConsoleSender());
        Map<String, MarkerSet> sets = new HashMap<>();
        for (World w : Bukkit.getWorlds()) {
            sets.put(w.getName(), MarkerSet.builder().label(m.raw(lang, "map.set")).toggleable(true).build());
        }
        long now = System.currentTimeMillis();
        for (Claim c : land.all()) {
            MarkerSet set = sets.get(c.box().world());
            World w = Bukkit.getWorld(c.box().world());
            if (set == null || w == null) {
                continue;
            }
            Money price = prices.get(c.id());
            String name = c.name().isBlank() ? (c.serverRun() ? m.raw(lang, "land.server-land")
                    : m.raw(lang, "land.someones").replace("<player>", String.valueOf(c.ownerName()))) : c.name();
            StringBuilder detail = new StringBuilder("<b>").append(html(name)).append("</b>");
            if (!c.serverRun()) {
                detail.append("<br>").append(html(m.raw(lang, "map.owner"))).append(' ').append(html(
                        String.valueOf(c.ownerName())));
            }
            detail.append("<br>").append(c.box().width()).append(" × ").append(c.box().length());
            if (price != null) {
                detail.append("<br><b>").append(html(m.raw(lang, "map.for-sale").replace("<price>",
                        plugin.accounts().format(price)))).append("</b>");
            }
            List<Plot> plots = land.plots(c.id());
            long free = plots.stream().filter(p -> !p.rented(now)).count();
            if (free > 0) {
                detail.append("<br>").append(html(m.raw(lang, "map.plots").replace("<count>", Long.toString(free))));
            }
            boolean sale = price != null;
            set.put("land-" + c.id(), ShapeMarker.builder()
                    .label(name)
                    .detail(detail.toString())
                    .shape(Shape.createRect(c.box().minX(), c.box().minZ(), c.box().maxX() + 1, c.box().maxZ() + 1),
                            w.getSeaLevel())
                    .lineColor(sale ? SALE : c.serverRun() ? SERVER : PLAYER)
                    .fillColor(sale ? SALE_FILL : c.serverRun() ? SERVER_FILL : PLAYER_FILL)
                    .lineWidth(2)
                    .depthTestEnabled(false)
                    .build());
        }
        for (Map.Entry<String, MarkerSet> e : sets.entrySet()) {
            World w = Bukkit.getWorld(e.getKey());
            a.getWorld(w).ifPresent(bw -> {
                for (BlueMapMap map : bw.getMaps()) {
                    map.getMarkerSets().put(SET, e.getValue());
                }
            });
        }
    }

    private static final Set<Character> SPECIAL = Set.of('<', '>', '&', '"', '\'');

    static String html(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (char ch : s.toCharArray()) {
            if (SPECIAL.contains(ch)) {
                b.append("&#").append((int) ch).append(';');
            } else {
                b.append(ch);
            }
        }
        return b.toString();
    }
}
