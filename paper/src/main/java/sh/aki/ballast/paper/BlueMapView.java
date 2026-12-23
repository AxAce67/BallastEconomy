package sh.aki.ballast.paper;

import de.bluecolored.bluemap.api.BlueMapAPI;
import de.bluecolored.bluemap.api.BlueMapMap;
import de.bluecolored.bluemap.api.markers.MarkerSet;
import de.bluecolored.bluemap.api.markers.POIMarker;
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

/** Land and shops on BlueMap. It forgets markers when it reloads, so they are drawn again whenever it starts. */
final class BlueMapView implements WorldMap.View {

    private static final String LAND = "ballast-land";
    private static final String SHOPS = "ballast-shops";

    private final Consumer<BlueMapAPI> enabled;
    private final Consumer<BlueMapAPI> disabled = a -> this.api = null;
    private volatile BlueMapAPI api;

    /** @param redraw run on the main thread whenever BlueMap has started */
    BlueMapView(BallastPlugin plugin, Runnable redraw) {
        this.enabled = a -> {
            this.api = a;
            Bukkit.getScheduler().runTask(plugin, redraw);
        };
        BlueMapAPI.onEnable(enabled);
        BlueMapAPI.onDisable(disabled);
    }

    @Override
    public boolean ready() {
        return api != null;
    }

    @Override
    public void stop() {
        BlueMapAPI.unregisterListener(enabled);
        BlueMapAPI.unregisterListener(disabled);
    }

    @Override
    public void draw(String landName, List<WorldMap.Area> land, String shopsName, List<WorldMap.Pin> shops) {
        if (land != null) {
            Map<World, MarkerSet> sets = sets(landName);
            for (WorldMap.Area a : land) {
                float fill = switch (a.kind()) {
                    case PLAYER -> 0.15f;
                    case SERVER -> 0.12f;
                    case SALE -> 0.2f;
                };
                sets.get(a.world()).put(a.id(), ShapeMarker.builder()
                        .label(a.name())
                        .detail(detail(a.name(), a.lines()))
                        .shape(Shape.createRect(a.minX(), a.minZ(), a.maxX() + 1, a.maxZ() + 1), a.world().getSeaLevel())
                        .lineColor(new Color(a.kind().rgb, 1f))
                        .fillColor(new Color(a.kind().rgb, fill))
                        .lineWidth(2)
                        .depthTestEnabled(false)
                        .build());
            }
            put(LAND, sets);
        }
        Map<World, MarkerSet> sets = sets(shopsName);
        for (WorldMap.Pin p : shops) {
            sets.get(p.world()).put(p.id(), POIMarker.builder()
                    .label(p.name())
                    .detail(detail(p.name(), p.lines()))
                    .position(p.x() + 0.5, p.y() + 1.0, p.z() + 0.5)
                    .maxDistance(1000)
                    .build());
        }
        put(SHOPS, sets);
    }

    private static Map<World, MarkerSet> sets(String name) {
        Map<World, MarkerSet> sets = new HashMap<>();
        for (World w : Bukkit.getWorlds()) {
            sets.put(w, MarkerSet.builder().label(name).toggleable(true).build());
        }
        return sets;
    }

    /** One set for each world; a world without markers gets none, so no empty switch shows. */
    private void put(String id, Map<World, MarkerSet> sets) {
        BlueMapAPI a = api;
        if (a == null) {
            return;
        }
        sets.forEach((w, set) -> a.getWorld(w).ifPresent(bw -> {
            for (BlueMapMap map : bw.getMaps()) {
                if (set.getMarkers().isEmpty()) {
                    map.getMarkerSets().remove(id);
                } else {
                    map.getMarkerSets().put(id, set);
                }
            }
        }));
    }

    private static String detail(String name, List<String> lines) {
        StringBuilder b = new StringBuilder("<b>").append(html(name)).append("</b>");
        lines.forEach(l -> b.append("<br>").append(html(l)));
        return b.toString();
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
