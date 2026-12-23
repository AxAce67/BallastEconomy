package sh.aki.ballast.paper;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.Status;
import sh.aki.ballast.core.land.Box;
import sh.aki.ballast.core.land.Claim;
import sh.aki.ballast.core.land.ClaimIndex;
import sh.aki.ballast.core.land.Flag;
import sh.aki.ballast.core.land.LandPricing;
import sh.aki.ballast.core.land.LandStore;
import sh.aki.ballast.core.land.LandTrade;
import sh.aki.ballast.core.land.Plot;
import sh.aki.ballast.core.land.Role;
import sh.aki.ballast.core.tuning.Tuner;

/**
 * Land on this server. The index of who owns what lives on the main thread, so protection checks never wait on
 * the database; changes go to the database first and then into the index.
 */
final class Land {

    record Settings(Set<String> worlds, Material tool, int minWidth, long maxArea, int gap, int maxClaims,
            double refund, int graceDays, LandPricing pricing, double saleFee, int maxRentDays) {

        boolean on(World world) {
            return worlds.isEmpty() || worlds.contains(world.getName());
        }
    }

    /** Corners picked with the tool; {@code resizing} is the land whose corner is being moved, or -1. */
    private static final class Selection {
        String world;
        int[] first;
        int[] second;
        long resizing = -1;
        int[] fixed;
    }

    static final long DAY = 86_400_000L;
    /** Shorter stops, a restart say, are not worth putting anything off for. */
    private static final long LEAST_STOP = 3_600_000L;
    /** Blocks nobody should be put on or in. */
    private static final Set<Material> HARMFUL = Set.of(Material.FIRE, Material.SOUL_FIRE, Material.CAMPFIRE,
            Material.SOUL_CAMPFIRE, Material.MAGMA_BLOCK, Material.CACTUS, Material.SWEET_BERRY_BUSH,
            Material.WITHER_ROSE, Material.POWDER_SNOW, Material.NETHER_PORTAL, Material.END_PORTAL);
    private static final Particle.DustOptions MINE = new Particle.DustOptions(Color.fromRGB(0x3ccf4e), 1.2f);
    private static final Particle.DustOptions OTHERS = new Particle.DustOptions(Color.fromRGB(0xe04646), 1.2f);
    private static final Particle.DustOptions SERVER = new Particle.DustOptions(Color.fromRGB(0xf0c419), 1.2f);
    private static final Particle.DustOptions PICK = new Particle.DustOptions(Color.WHITE, 1.2f);

    private final BallastPlugin plugin;
    private final LandStore store;
    private final LandTrade trade;
    private final ClaimIndex index = new ClaimIndex();
    /** Plots by land, on this server. Changed on the main thread; the web pages read it too. */
    private final Map<Long, List<Plot>> plots = new ConcurrentHashMap<>();
    private final Map<UUID, Selection> selections = new HashMap<>();
    private final Map<UUID, Long> showing = new HashMap<>();
    private final Set<UUID> bypass = new HashSet<>();
    private volatile Settings settings;

    Land(BallastPlugin plugin, LandStore store, Settings settings) {
        this.plugin = plugin;
        this.store = store;
        this.trade = new LandTrade(plugin.accounts().store(), store);
        this.settings = settings;
    }

    LandTrade trade() {
        return trade;
    }

    Settings settings() {
        return settings;
    }

    void settings(Settings s) {
        this.settings = s;
    }

    LandStore store() {
        return store;
    }

    /** Loads this server's land. Blocks; at start-up. */
    void load() throws SQLException {
        long stopped = store.running(plugin.serverName(), LEAST_STOP);
        if (stopped > 0) {
            plugin.getLogger().info("The server was stopped for about " + Math.round(stopped / 3_600_000.0)
                    + " hours: land tax and rents are put off by that long.");
        }
        List<Claim> all = store.load(plugin.serverName());
        index.clear();
        for (Claim c : all) {
            index.put(c);
        }
        List<Plot> all2 = trade.plots(plugin.serverName());
        plots.clear();
        plots.putAll(LandTrade.byClaim(all2));
        plugin.getLogger().info("Loaded " + all.size() + " pieces of land and " + all2.size() + " plots.");
    }

    /** Reads this server's plots again. Worker thread. */
    void reloadPlots() throws SQLException {
        Map<Long, List<Plot>> fresh = LandTrade.byClaim(trade.plots(plugin.serverName()));
        Bukkit.getScheduler().runTask(plugin, () -> {
            plots.clear();
            plots.putAll(fresh);
        });
    }

    List<Plot> plots(long claimId) {
        return plots.getOrDefault(claimId, List.of());
    }

    /** The plot at a block of the given land, rented or not. */
    Plot plotAt(Claim c, String world, int x, int y, int z) {
        for (Plot p : plots(c.id())) {
            if (p.contains(world, x, y, z)) {
                return p;
            }
        }
        return null;
    }

    Plot plotAt(Location l) {
        Claim c = at(l);
        return c == null ? null : plotAt(c, l.getWorld().getName(), l.getBlockX(), l.getBlockY(), l.getBlockZ());
    }

    // --- Looking things up (main thread) --------------------------------------------------------------------

    Claim at(Location l) {
        return index.at(l.getWorld().getName(), l.getBlockX(), l.getBlockZ());
    }

    Claim at(Block b) {
        return index.at(b.getWorld().getName(), b.getX(), b.getZ());
    }

    Claim get(long id) {
        return index.get(id);
    }

    List<Claim> all() {
        return index.all();
    }

    /** Whether the player may do this here. Wilderness allows everything; admins in bypass mode too. */
    boolean can(Player p, Location l, Flag flag) {
        return can(p, l.getWorld().getName(), l.getBlockX(), l.getBlockY(), l.getBlockZ(), flag);
    }

    boolean can(Player p, Block b, Flag flag) {
        return can(p, b.getWorld().getName(), b.getX(), b.getY(), b.getZ(), flag);
    }

    /**
     * Inside a rented plot the tenant may do anything and the land's owner keeps their rights; everyone else is a
     * visitor there (banned stays banned), so members can't walk into a tenant's room and take things.
     */
    private boolean can(Player p, String world, int x, int y, int z, Flag flag) {
        Claim c = index.at(world, x, z);
        UUID id = p.getUniqueId();
        if (c == null || bypass.contains(id)) {
            return true;
        }
        Plot plot = plotAt(c, world, x, y, z);
        if (plot != null && plot.rented(System.currentTimeMillis())) {
            if (id.equals(plot.tenant()) || id.equals(c.owner())) {
                return true;
            }
            Role role = c.role(id);
            return role == Role.BANNED ? false : flag == Flag.ENTER ? c.allows(id, flag)
                    : c.flags().get(Role.VISITOR).contains(flag);
        }
        return c.allows(id, flag);
    }

    boolean manages(Player p, Claim c) {
        if (c.serverRun()) {
            return p.hasPermission("ballast.land.admin");
        }
        return c.manages(p.getUniqueId()) || bypass.contains(p.getUniqueId());
    }

    /** The owner, or an admin on server land: who may do what costs or gives back the owner's money. */
    boolean owns(Player p, Claim c) {
        return c.serverRun() ? manages(p, c) : p.getUniqueId().equals(c.owner());
    }

    boolean toggleBypass(Player p) {
        if (!bypass.remove(p.getUniqueId())) {
            bypass.add(p.getUniqueId());
            return true;
        }
        return false;
    }

    void forget(Player p) {
        selections.remove(p.getUniqueId());
        showing.remove(p.getUniqueId());
        bypass.remove(p.getUniqueId());
    }

    /** The name to show: the land's own, or "<owner>'s land". */
    String title(Player viewer, Claim c) {
        if (!c.name().isBlank()) {
            return c.name();
        }
        Messages m = plugin.messages();
        String raw = c.serverRun() ? m.raw(m.language(viewer), "land.server-land")
                : m.raw(m.language(viewer), "land.someones").replace("<player>", String.valueOf(c.ownerName()));
        return raw;
    }

    long dailyTax(Claim c, int owned) {
        return c.serverRun() ? 0 : tax(c.box().area(), owned);
    }

    /** What land of this area costs, with the tuning applied. */
    long price(long area) {
        return (long) Math.ceil(settings.pricing().price(area) * tuned() - 1e-9);
    }

    /** Daily tax, with the tuning applied. At least 1. */
    long tax(long area, int owned) {
        return Math.max(1, (long) Math.ceil(settings.pricing().dailyTax(area, owned) * tuned() - 1e-9));
    }

    private double tuned() {
        Tuning t = plugin.tuning();
        return t == null ? 1.0 : t.value(Tuner.LAND);
    }

    // --- Picking corners -------------------------------------------------------------------------------------

    /** The tool was used on a block: left click the first corner, right click the second (or move a corner). */
    void pick(Player p, Block b, boolean first) {
        pick(p, b, first, true);
    }

    /** {@code tool}: picked with the tool, so a right click on a corner of your land moves that corner. */
    void pick(Player p, Block b, boolean first, boolean tool) {
        Messages m = plugin.messages();
        if (!settings.on(b.getWorld())) {
            m.send(p, "land.world-off");
            return;
        }
        Selection s = selections.computeIfAbsent(p.getUniqueId(), k -> new Selection());
        int[] here = {b.getX(), b.getZ(), b.getY()};
        if (!b.getWorld().getName().equals(s.world)) {
            s.first = null;
            s.second = null;
            s.resizing = -1;
            s.world = b.getWorld().getName();
        }
        showing.put(p.getUniqueId(), System.currentTimeMillis() + 60_000);
        if (s.resizing >= 0 && !first) {
            Claim c = index.get(s.resizing);
            s.resizing = -1;
            if (c != null && owns(p, c)) {
                resize(p, c, Box.of(s.world, s.fixed[0], s.fixed[1], here[0], here[1]));
            }
            return;
        }
        Claim c = at(b);
        if (tool && !first && c != null && owns(p, c) && corner(c.box(), here) != null) {
            s.resizing = c.id();
            s.fixed = opposite(c.box(), here);
            m.send(p, "land.resize.started");
            return;
        }
        if (first) {
            s.first = here;
        } else {
            s.second = here;
        }
        m.send(p, first ? "land.pick.first" : "land.pick.second", Placeholder.unparsed("x",
                Integer.toString(here[0])), Placeholder.unparsed("z", Integer.toString(here[1])));
        if (s.first != null && s.second != null) {
            Box box = Box.of(s.world, s.first[0], s.first[1], s.second[0], s.second[1]);
            Claim inside = at(b);
            if (inside != null && box.world().equals(inside.box().world())
                    && inside.box().contains(s.world, s.first[0], s.first[1])
                    && inside.box().contains(s.world, s.second[0], s.second[1])
                    && (p.getUniqueId().equals(inside.owner()) || inside.serverRun() && manages(p, inside))) {
                // Both corners on your own land: you're marking out a plot.
                m.send(p, "plot.picked", Placeholder.unparsed("size", box.width() + "×"
                        + (Math.abs(s.first[2] - s.second[2]) + 1) + "×" + box.length()));
            } else if (check(p, box, null)) {
                m.send(p, "land.pick.ready", Placeholder.unparsed("width", Integer.toString(box.width())),
                        Placeholder.unparsed("length", Integer.toString(box.length())),
                        Placeholder.unparsed("price", plugin.accounts().format(Money.of(
                                price(box.area())))));
            }
        }
    }

    /** The two picked corners with their heights, {x, z, y} each, or null. */
    int[][] corners(Player p) {
        Selection s = selections.get(p.getUniqueId());
        return s == null || s.first == null || s.second == null || !p.getWorld().getName().equals(s.world) ? null
                : new int[][] {s.first, s.second};
    }

    void clearSelection(Player p) {
        selections.remove(p.getUniqueId());
    }

    Box selection(Player p) {
        Selection s = selections.get(p.getUniqueId());
        return s == null || s.first == null || s.second == null ? null
                : Box.of(s.world, s.first[0], s.first[1], s.second[0], s.second[1]);
    }

    private static int[] corner(Box b, int[] at) {
        boolean x = at[0] == b.minX() || at[0] == b.maxX();
        boolean z = at[1] == b.minZ() || at[1] == b.maxZ();
        return x && z ? at : null;
    }

    private static int[] opposite(Box b, int[] at) {
        return new int[] {at[0] == b.minX() ? b.maxX() : b.minX(), at[1] == b.minZ() ? b.maxZ() : b.minZ()};
    }

    /** Size limits and neighbours, checked here first so the player hears why straight away. */
    private boolean check(Player p, Box box, Claim self) {
        Messages m = plugin.messages();
        Settings s = settings;
        boolean admin = self != null && self.serverRun();
        if (!admin && (box.width() < s.minWidth() || box.length() < s.minWidth())) {
            m.send(p, "land.too-narrow", Placeholder.unparsed("min", Integer.toString(s.minWidth())));
            return false;
        }
        if (!admin && box.area() > s.maxArea()) {
            m.send(p, "land.too-big", Placeholder.unparsed("max", Long.toString(s.maxArea())));
            return false;
        }
        for (Claim other : index.near(box, s.gap())) {
            if (self != null && other.id() == self.id()) {
                continue;
            }
            boolean mine = !other.serverRun() && p.getUniqueId().equals(other.owner());
            if (other.box().near(box, mine || admin ? 0 : s.gap())) {
                m.send(p, "land.in-the-way", Placeholder.unparsed("land", title(p, other)),
                        Placeholder.unparsed("gap", Integer.toString(s.gap())));
                return false;
            }
        }
        return true;
    }

    // --- Buying, resizing, giving up -------------------------------------------------------------------------

    /** Shows the price of the selection and buys it on yes. {@code serverRun}: an admin area, free. */
    void buy(Player p, boolean serverRun) {
        Messages m = plugin.messages();
        Box box = selection(p);
        if (box == null) {
            m.send(p, "land.pick.none", Placeholder.unparsed("tool", settings.tool().getKey().getKey()));
            return;
        }
        Claim draft = new Claim(0, serverRun ? null : p.getUniqueId(), p.getName(), "", plugin.serverName(), box,
                serverRun ? Map.of(Role.VISITOR, Set.of(Flag.ENTER, Flag.DOORS)) : Claim.defaultFlags(), Set.of(),
                Map.of(), System.currentTimeMillis() + DAY, 0);
        if (!serverRun && !check(p, box, null) || serverRun && !check(p, box, draft)) {
            return;
        }
        long price = serverRun ? 0 : price(box.area());
        UUID id = p.getUniqueId();
        plugin.accounts().async(() -> {
            int owned = serverRun ? 0 : store.count(id);
            if (!serverRun && owned >= settings.maxClaims()) {
                m.send(p, "land.too-many", Placeholder.unparsed("max", Integer.toString(settings.maxClaims())));
                return;
            }
            long tax = serverRun ? 0 : tax(box.area(), owned + 1);
            Bukkit.getScheduler().runTask(plugin, () -> {
                List<Component> lines = new ArrayList<>();
                lines.add(m.get(p, "land.buy.size", Placeholder.unparsed("width", Integer.toString(box.width())),
                        Placeholder.unparsed("length", Integer.toString(box.length())),
                        Placeholder.unparsed("area", Long.toString(box.area()))));
                if (!serverRun) {
                    lines.add(m.get(p, "land.buy.price", Placeholder.unparsed("price",
                            plugin.accounts().format(Money.of(price)))));
                    lines.add(m.get(p, "land.buy.tax", Placeholder.unparsed("tax",
                            plugin.accounts().format(Money.of(tax)))));
                }
                plugin.dialogs().confirm(p, m.get(p, serverRun ? "land.buy.title-server" : "land.buy.title"), null,
                        lines, m.get(p, "land.buy.confirm"), m.get(p, "cancel"), () -> plugin.accounts().async(() -> {
                            LandStore.Result r = store.create(draft, price, settings.gap());
                            Bukkit.getScheduler().runTask(plugin, () -> bought(p, r));
                        }, () -> m.send(p, "error")));
            });
        }, () -> m.send(p, "error"));
    }

    private void bought(Player p, LandStore.Result r) {
        Messages m = plugin.messages();
        switch (r.status()) {
            case OK -> {
                index.put(r.claim());
                selections.remove(p.getUniqueId());
                showing.put(p.getUniqueId(), System.currentTimeMillis() + 10_000);
                refreshBalance(p.getUniqueId());
                m.send(p, "land.bought");
            }
            case NOT_ENOUGH -> m.send(p, "land.no-money");
            case INVALID -> m.send(p, "land.in-the-way", Placeholder.unparsed("land", title(p, r.claim())),
                    Placeholder.unparsed("gap", Integer.toString(settings.gap())));
            default -> m.send(p, "error");
        }
    }

    private void resize(Player p, Claim c, Box to) {
        Messages m = plugin.messages();
        if (!to.world().equals(c.box().world()) || !check(p, to, c)) {
            return;
        }
        if (!plotsFit(p, c, to)) {
            return;
        }
        long diff = c.serverRun() ? 0 : price(to.area()) - price(c.box().area());
        long charge = Math.max(0, diff);
        long refund = diff < 0 ? (long) Math.floor(-diff * settings.refund()) : 0;
        List<Component> lines = List.of(
                m.get(p, "land.buy.size", Placeholder.unparsed("width", Integer.toString(to.width())),
                        Placeholder.unparsed("length", Integer.toString(to.length())),
                        Placeholder.unparsed("area", Long.toString(to.area()))),
                m.get(p, charge > 0 ? "land.resize.pay" : "land.resize.back", Placeholder.unparsed("price",
                        plugin.accounts().format(Money.of(charge > 0 ? charge : refund)))));
        plugin.dialogs().confirm(p, m.get(p, "land.resize.title"), null, lines, m.get(p, "land.resize.confirm"),
                m.get(p, "cancel"), () -> {
                    if (plotsFit(p, c, to)) {
                        plugin.accounts().async(() -> {
                            LandStore.Result r = store.resize(c, to, charge, refund, settings.gap());
                            Bukkit.getScheduler().runTask(plugin, () -> resized(p, c, r));
                        }, () -> m.send(p, "error"));
                    }
                });
    }

    /** Whether every plot stays on the land when its edges move to {@code to}; says which one doesn't. */
    private boolean plotsFit(Player p, Claim c, Box to) {
        for (Plot plot : plots(c.id())) {
            if (!plot.within(to)) {
                plugin.messages().send(p, "plot.in-the-way", Placeholder.unparsed("plot", plot.name()));
                return false;
            }
        }
        return true;
    }

    private void resized(Player p, Claim c, LandStore.Result r) {
        Messages m = plugin.messages();
        switch (r.status()) {
            case OK -> {
                // Only the edges: roles and settings may have changed while the dialog was open.
                Claim now = index.get(c.id());
                index.put(now == null ? r.claim() : now.withBox(r.claim().box()));
                showing.put(p.getUniqueId(), System.currentTimeMillis() + 10_000);
                refreshBalance(c.owner());
                m.send(p, "land.resized");
            }
            case NOT_ENOUGH -> m.send(p, "land.no-money");
            case INVALID -> m.send(p, "land.in-the-way", Placeholder.unparsed("land", title(p, r.claim())),
                    Placeholder.unparsed("gap", Integer.toString(settings.gap())));
            default -> m.send(p, "land.changed");
        }
    }

    void abandon(Player p, Claim c) {
        Messages m = plugin.messages();
        if (rentedOut(p, c)) {
            return;
        }
        long refund = c.serverRun() ? 0 : (long) Math.floor(price(c.box().area())
                * settings.refund());
        plugin.dialogs().confirm(p, m.get(p, "land.abandon.title"), null, List.of(
                m.get(p, "land.abandon.back", Placeholder.unparsed("price", plugin.accounts().format(Money.of(refund)))),
                m.get(p, "land.abandon.warn")), m.get(p, "land.abandon.confirm"), m.get(p, "cancel"),
                () -> {
                    // Someone may have rented a plot while the question was open.
                    if (!rentedOut(p, c)) {
                        giveUp(p, c, refund);
                    }
                });
    }

    /** Whether a plot of the land is rented; says which one. */
    private boolean rentedOut(Player p, Claim c) {
        long now = System.currentTimeMillis();
        for (Plot plot : plots(c.id())) {
            if (plot.rented(now)) {
                plugin.messages().send(p, "plot.still-rented", Placeholder.unparsed("plot", plot.name()));
                return true;
            }
        }
        return false;
    }

    private void giveUp(Player p, Claim c, long refund) {
        Messages m = plugin.messages();
        plugin.accounts().async(() -> {
            boolean done = store.giveUp(c, refund);
            Claim left = done ? null : store.get(c.id());
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (left != null) {
                    // Changed meanwhile (sold, say): it is still someone's, and stays protected.
                    index.put(left);
                } else {
                    index.remove(c.id());
                    plots.remove(c.id());
                }
                if (done) {
                    refreshBalance(c.owner());
                    m.send(p, "land.abandoned");
                } else {
                    m.send(p, "land.changed");
                }
            });
        }, () -> m.send(p, "error"));
    }

    // --- Settings and people ---------------------------------------------------------------------------------

    /** Puts land changed elsewhere (bought, say) into the index. Main thread. */
    void replace(Claim c) {
        index.put(c);
    }

    /** Saves new settings (name, flags, options). Main thread. */
    void update(Claim changed) {
        index.put(changed);
        plugin.accounts().async(() -> store.saveSettings(changed), () -> { });
    }

    /** Gives a player a role. Main thread. Banned players standing on the land are put outside it. */
    void setRole(Claim c, UUID player, Role role) {
        Claim changed = c.withRole(player, role);
        index.put(changed);
        plugin.accounts().async(() -> store.setRole(c.id(), player, role), () -> { });
        Player there = Bukkit.getPlayer(player);
        if (there != null && !changed.allows(player, Flag.ENTER) && changed.equals(at(there.getLocation()))) {
            putOutside(there, changed);
        }
    }

    /**
     * Moves a player to just outside the land, on the side nearest to them where there is ground to stand on, or
     * to the world's spawn when no side has any.
     */
    void putOutside(Player p, Claim c) {
        Location l = p.getLocation();
        Box b = c.box();
        int x = l.getBlockX();
        int z = l.getBlockZ();
        int west = x - b.minX();
        int east = b.maxX() - x;
        int north = z - b.minZ();
        int south = b.maxZ() - z;
        List<int[]> sides = new ArrayList<>(List.of(new int[] {west, b.minX() - 1, z}, new int[] {east, b.maxX() + 1, z},
                new int[] {north, x, b.minZ() - 1}, new int[] {south, x, b.maxZ() + 1}));
        sides.sort(Comparator.comparingInt(s -> s[0]));
        World w = l.getWorld();
        for (int[] s : sides) {
            Integer y = standing(w, s[1], s[2], l.getBlockY());
            if (y != null && can(p, w.getName(), s[1], y, s[2], Flag.ENTER)) {
                p.teleportAsync(new Location(w, s[1] + 0.5, y, s[2] + 0.5, l.getYaw(), l.getPitch()));
                return;
            }
        }
        p.teleportAsync(w.getSpawnLocation().add(0.5, 0, 0.5));
    }

    /** The height nearest to {@code from} where a player can stand in this column, or null. Never on the Nether's roof. */
    private static Integer standing(World w, int x, int z, int from) {
        int bottom = w.getMinHeight();
        int top = w.getEnvironment() == World.Environment.NETHER ? w.getMinHeight() + w.getLogicalHeight() - 2
                : w.getMaxHeight();
        for (int d = 0; d <= top - bottom; d++) {
            for (int y : new int[] {from + d, from - d}) {
                if (y > bottom && y < top && safe(w, x, y, z)) {
                    return y;
                }
            }
        }
        return null;
    }

    private static boolean safe(World w, int x, int y, int z) {
        Block feet = w.getBlockAt(x, y, z);
        Block head = w.getBlockAt(x, y + 1, z);
        Material ground = w.getBlockAt(x, y - 1, z).getType();
        return feet.isPassable() && !feet.isLiquid() && !HARMFUL.contains(feet.getType())
                && head.isPassable() && !head.isLiquid()
                && (ground.isSolid() || ground == Material.WATER) && !HARMFUL.contains(ground);
    }

    // --- Tax -------------------------------------------------------------------------------------------------

    /** Pays {@code days} of tax ahead. */
    void prepay(Player p, Claim c, int days) {
        Messages m = plugin.messages();
        plugin.accounts().async(() -> {
            long tax = dailyTax(c, store.count(c.owner())) * days;
            Claim fresh = store.get(c.id());
            // The tax comes from the owner's money, and the land may have been sold since the form opened.
            if (fresh == null || !p.getUniqueId().equals(fresh.owner())) {
                m.send(p, "land.changed");
                return;
            }
            long from = Math.max(fresh.paidUntil(), System.currentTimeMillis());
            if (from - System.currentTimeMillis() + days * DAY > 60 * DAY) {
                m.send(p, "land.tax.too-far");
                return;
            }
            Status s = store.payTax(fresh, tax, from + days * DAY);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (s == Status.OK) {
                    paidUntil(c.id(), from + days * DAY);
                    refreshBalance(c.owner());
                    m.send(p, "land.tax.paid", Placeholder.unparsed("price",
                            plugin.accounts().format(Money.of(tax))), Placeholder.unparsed("days",
                                    Integer.toString(days)));
                } else {
                    m.send(p, s == Status.NOT_ENOUGH ? "land.no-money" : "land.changed");
                }
            });
        }, () -> m.send(p, "error"));
    }

    /**
     * Collects the tax that is due on this server's land, a day at a time. Land whose tax is unpaid for longer than
     * the grace days is let go. Worker thread.
     */
    void collect() throws SQLException {
        store.running(plugin.serverName(), Long.MAX_VALUE);
        long now = System.currentTimeMillis();
        List<Plot> ended = trade.expire(plugin.serverName(), now);
        for (Plot p : ended) {
            Player tenant = Bukkit.getPlayer(p.tenant());
            if (tenant != null) {
                plugin.messages().send(tenant, "plot.ended", Placeholder.unparsed("plot", p.name()));
            }
        }
        if (!ended.isEmpty()) {
            reloadPlots();
        }
        List<Claim> due = new ArrayList<>();
        for (Claim c : snapshot()) {
            if (!c.serverRun() && c.paidUntil() <= now) {
                due.add(c);
            }
        }
        for (Claim c : due) {
            try {
                collect(c, now);
            } catch (SQLException | RuntimeException e) {
                plugin.getLogger().log(Level.WARNING, "Could not collect the tax of land " + c.id(), e);
            }
        }
    }

    /** Notes how far the tax is paid, keeping whatever else changed meanwhile. Main thread. */
    private void paidUntil(long id, long until) {
        Claim now = index.get(id);
        if (now != null) {
            index.put(now.withPaidUntil(until));
        }
    }

    private void collect(Claim c, long now) throws SQLException {
        Messages m = plugin.messages();
        Claim fresh = store.get(c.id());
        if (fresh == null || fresh.paidUntil() > now) {
            return;
        }
        long tax = dailyTax(fresh, store.count(fresh.owner()));
        Status s = store.payTax(fresh, tax, fresh.paidUntil() + DAY);
        Player owner = Bukkit.getPlayer(fresh.owner());
        if (s == Status.OK) {
            refreshBalance(fresh.owner());
            Bukkit.getScheduler().runTask(plugin, () -> paidUntil(fresh.id(), fresh.paidUntil() + DAY));
            return;
        }
        if (s != Status.NOT_ENOUGH) {
            return;
        }
        long overdue = now - fresh.paidUntil();
        if (overdue > settings.graceDays() * DAY) {
            if (store.delete(fresh, 0)) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    index.remove(fresh.id());
                    plots.remove(fresh.id());
                });
                plugin.getLogger().info("Let go of land " + fresh.id() + " (" + fresh.ownerName()
                        + "): tax unpaid for " + settings.graceDays() + " days.");
                if (owner != null) {
                    m.send(owner, "land.tax.lost", Placeholder.unparsed("land", fresh.name().isBlank()
                            ? Long.toString(fresh.id()) : fresh.name()));
                }
            }
        } else if (owner != null) {
            long left = Math.max(0, settings.graceDays() - overdue / DAY);
            m.send(owner, "land.tax.overdue", Placeholder.unparsed("days", Long.toString(left)),
                    Placeholder.unparsed("price", plugin.accounts().format(Money.of(tax))));
        }
    }

    /** Tells a joining owner about land with unpaid tax. Main thread. */
    void remind(Player p) {
        long now = System.currentTimeMillis();
        for (Claim c : index.all()) {
            if (p.getUniqueId().equals(c.owner()) && c.paidUntil() <= now) {
                long left = Math.max(0, settings.graceDays() - (now - c.paidUntil()) / DAY);
                plugin.messages().send(p, "land.tax.reminder", Placeholder.unparsed("land", title(p, c)),
                        Placeholder.unparsed("days", Long.toString(left)));
            }
        }
    }

    private List<Claim> snapshot() {
        if (Bukkit.isPrimaryThread()) {
            return index.all();
        }
        try {
            return Bukkit.getScheduler().callSyncMethod(plugin, index::all).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return List.of();
        } catch (ExecutionException e) {
            throw new IllegalStateException(e);
        }
    }

    void refreshBalance(UUID id) {
        if (id != null) {
            plugin.accounts().async(() -> plugin.accounts().refresh(id), () -> { });
        }
    }

    // --- Showing borders -------------------------------------------------------------------------------------

    void show(Player p, int seconds) {
        showing.put(p.getUniqueId(), System.currentTimeMillis() + seconds * 1000L);
    }

    /** Draws borders for players holding the tool or who asked to see them. Main thread, a few times a second. */
    void draw() {
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            Long until = showing.get(p.getUniqueId());
            boolean holding = p.getInventory().getItemInMainHand().getType() == settings.tool();
            if (!holding && (until == null || until < now)) {
                continue;
            }
            Location l = p.getLocation();
            Box around = new Box(l.getWorld().getName(), l.getBlockX() - 32, l.getBlockZ() - 32, l.getBlockX() + 32,
                    l.getBlockZ() + 32);
            for (Claim c : index.near(around, 0)) {
                edges(p, c.box(), c.serverRun() ? SERVER : p.getUniqueId().equals(c.owner()) ? MINE : OTHERS);
            }
            Box picked = selection(p);
            if (picked != null && picked.world().equals(l.getWorld().getName())) {
                edges(p, picked, PICK);
            } else {
                Selection s = selections.get(p.getUniqueId());
                if (s != null && s.first != null && l.getWorld().getName().equals(s.world)) {
                    edges(p, Box.of(s.world, s.first[0], s.first[1], s.first[0], s.first[1]), PICK);
                }
            }
        }
    }

    private static void edges(Player p, Box b, Particle.DustOptions color) {
        Location l = p.getLocation();
        double y = l.getY() + 0.6;
        double x0 = b.minX();
        double x1 = b.maxX() + 1;
        double z0 = b.minZ();
        double z1 = b.maxZ() + 1;
        for (double x = x0; x <= x1; x += 1) {
            dot(p, x, y, z0, color);
            dot(p, x, y, z1, color);
        }
        for (double z = z0 + 1; z < z1; z += 1) {
            dot(p, x0, y, z, color);
            dot(p, x1, y, z, color);
        }
    }

    private static void dot(Player p, double x, double y, double z, Particle.DustOptions color) {
        Location l = p.getLocation();
        double dx = x - l.getX();
        double dz = z - l.getZ();
        if (dx * dx + dz * dz < 24 * 24) {
            p.spawnParticle(Particle.DUST, x, y, z, 1, 0, 0, 0, 0, color);
        }
    }
}
