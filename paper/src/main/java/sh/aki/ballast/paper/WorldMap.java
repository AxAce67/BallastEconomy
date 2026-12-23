package sh.aki.ballast.paper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.World;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.land.Claim;
import sh.aki.ballast.core.land.Plot;
import sh.aki.ballast.core.land.Sale;
import sh.aki.ballast.core.shop.Shop;

/**
 * Shows this server's land (who owns it, plots to rent, land for sale) and the shops whose owners want it on the web
 * maps that are installed. Redrawn every minute, and at once when a shop is put on the map or taken off.
 */
final class WorldMap {

    /** A piece of land. {@code lines} are plain text. */
    record Area(String id, World world, int minX, int minZ, int maxX, int maxZ, String name, List<String> lines,
            Kind kind) {
    }

    /** A shop chest. */
    record Pin(String id, World world, int x, int y, int z, String name, List<String> lines) {
    }

    enum Kind {
        PLAYER(0x2f6fdf), SERVER(0xd9a400), SALE(0xe0563b);

        final int rgb;

        Kind(int rgb) {
            this.rgb = rgb;
        }
    }

    /** A map plugin. Each has its own class, made only when that plugin is there, so nothing else touches its classes. */
    interface View {
        /** Whether it can be drawn on right now. */
        boolean ready();

        /** Replaces what was drawn before; a null list is left alone. Main thread. */
        void draw(String landName, List<Area> land, String shopsName, List<Pin> shops);

        default void stop() {
        }
    }

    /** @param showsLand whether land is wanted on this one */
    private record Shown(View view, boolean showsLand) {
    }

    private final BallastPlugin plugin;
    private final List<Shown> views = new ArrayList<>();

    WorldMap(BallastPlugin plugin) {
        this.plugin = plugin;
    }

    void add(View view, boolean showsLand) {
        views.add(new Shown(view, showsLand));
    }

    boolean isEmpty() {
        return views.isEmpty();
    }

    void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, this::update, 20, 1200);
    }

    void stop() {
        views.forEach(v -> v.view().stop());
    }

    /** Reads what is for sale and which shops to show, then draws. */
    void update() {
        if (views.stream().noneMatch(v -> v.view().ready())) {
            return;
        }
        Land land = plugin.land();
        Shops shops = plugin.shops();
        plugin.accounts().async(() -> {
            Map<Long, Money> prices = new HashMap<>();
            if (land != null) {
                for (Sale s : land.trade().forSale(1000)) {
                    prices.put(s.claim().id(), s.price());
                }
            }
            List<Shop> shown = shops != null && shops.settings().map() ? shops.store().onMap(plugin.serverName())
                    : List.of();
            Bukkit.getScheduler().runTask(plugin, () -> draw(land == null ? null : areas(land, prices), pins(shown)));
        }, () -> { });
    }

    private void draw(List<Area> areas, List<Pin> pins) {
        String lang = lang();
        for (Shown v : views) {
            if (v.view().ready()) {
                v.view().draw(plugin.messages().raw(lang, "map.set"), v.showsLand() ? areas : null,
                        plugin.messages().raw(lang, "map.shops"), pins);
            }
        }
    }

    private String lang() {
        return plugin.messages().language(Bukkit.getConsoleSender());
    }

    private List<Area> areas(Land land, Map<Long, Money> prices) {
        Messages m = plugin.messages();
        String lang = lang();
        long now = System.currentTimeMillis();
        List<Area> out = new ArrayList<>();
        for (Claim c : land.all()) {
            World w = Bukkit.getWorld(c.box().world());
            if (w == null) {
                continue;
            }
            Money price = prices.get(c.id());
            String name = c.name().isBlank() ? (c.serverRun() ? m.raw(lang, "land.server-land")
                    : m.raw(lang, "land.someones").replace("<player>", String.valueOf(c.ownerName()))) : c.name();
            List<String> lines = new ArrayList<>();
            if (!c.serverRun()) {
                lines.add(m.raw(lang, "map.owner") + ' ' + c.ownerName());
            }
            lines.add(c.box().width() + " × " + c.box().length());
            if (price != null) {
                lines.add(m.raw(lang, "map.for-sale").replace("<price>", plugin.accounts().format(price)));
            }
            long free = land.plots(c.id()).stream().filter((Plot p) -> !p.rented(now)).count();
            if (free > 0) {
                lines.add(m.raw(lang, "map.plots").replace("<count>", Long.toString(free)));
            }
            out.add(new Area("land-" + c.id(), w, c.box().minX(), c.box().minZ(), c.box().maxX(), c.box().maxZ(), name,
                    lines, price != null ? Kind.SALE : c.serverRun() ? Kind.SERVER : Kind.PLAYER));
        }
        return out;
    }

    private List<Pin> pins(List<Shop> shops) {
        Messages m = plugin.messages();
        String lang = lang();
        List<Pin> out = new ArrayList<>();
        for (Shop s : shops) {
            World w = Bukkit.getWorld(s.world());
            if (w == null) {
                continue;
            }
            String item = plugin.japaneseNames().of(s.key(), s.name(), lang);
            out.add(new Pin("shop-" + s.id(), w, s.x(), s.y(), s.z(), item, List.of(
                    m.raw(lang, s.selling() ? "map.shop.sell" : "map.shop.buy")
                            .replace("<count>", Integer.toString(s.amount()))
                            .replace("<price>", plugin.accounts().format(s.price())),
                    m.raw(lang, "map.shop.owner").replace("<player>", String.valueOf(s.ownerName())))));
        }
        return out;
    }
}
