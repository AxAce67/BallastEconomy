package sh.aki.ballast.paper;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.Bukkit;
import sh.aki.feathermap.api.Area;
import sh.aki.feathermap.api.FeatherMapApi;
import sh.aki.feathermap.api.Icon;
import sh.aki.feathermap.api.Marker;
import sh.aki.feathermap.api.MarkerGroup;

/** Land and shops on FeatherMap. */
final class FeatherMapView implements WorldMap.View {

    private final BallastPlugin plugin;
    /** What each group holds, to take off what is gone. */
    private final Map<String, Set<String>> drawn = new HashMap<>();

    FeatherMapView(BallastPlugin plugin) {
        this.plugin = plugin;
    }

    private static FeatherMapApi api() {
        return Bukkit.getServicesManager().load(FeatherMapApi.class);
    }

    @Override
    public boolean ready() {
        return api() != null;
    }

    @Override
    public void draw(String landName, List<WorldMap.Area> land, String shopsName, List<WorldMap.Pin> shops) {
        FeatherMapApi api = api();
        if (land != null) {
            MarkerGroup g = api.group(plugin, "land", landName);
            Set<String> ids = new HashSet<>();
            for (WorldMap.Area a : land) {
                int sea = a.world().getSeaLevel();
                g.put(a.id(), Area.box(a.world().getName(), a.minX(), a.minZ(), a.maxX(), a.maxZ(), sea - 4, sea + 12,
                        a.name()).color(a.kind().rgb).text(String.join("\n", a.lines())));
                ids.add(a.id());
            }
            forget("land", g, ids);
        }
        if (!shops.isEmpty() || drawn.containsKey("shops")) {
            MarkerGroup g = api.group(plugin, "shops", shopsName);
            Set<String> ids = new HashSet<>();
            for (WorldMap.Pin p : shops) {
                g.put(p.id(), Marker.at(p.world().getName(), p.x(), p.y(), p.z(), p.name()).icon(Icon.SHOP)
                        .color(0x2e7d32).text(String.join("\n", p.lines())));
                ids.add(p.id());
            }
            forget("shops", g, ids);
        }
    }

    private void forget(String group, MarkerGroup g, Set<String> ids) {
        Set<String> before = drawn.put(group, ids);
        if (before != null) {
            before.stream().filter(id -> !ids.contains(id)).forEach(g::remove);
        }
    }
}
