package sh.aki.ballast.paper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.Status;
import sh.aki.ballast.core.land.Claim;
import sh.aki.ballast.core.land.LandTrade;
import sh.aki.ballast.core.land.Plot;
import sh.aki.ballast.core.land.Sale;

/** Selling land to other players and renting plots of it out. */
final class LandDeals {

    private final BallastPlugin plugin;
    private final Land land;

    LandDeals(BallastPlugin plugin, Land land) {
        this.plugin = plugin;
        this.land = land;
    }

    private LandTrade trade() {
        return land.trade();
    }

    private Messages m() {
        return plugin.messages();
    }

    private String money(long amount) {
        return plugin.accounts().format(Money.of(amount));
    }

    // --- Selling --------------------------------------------------------------------------------------------

    void sell(Player p, Claim c, long price) {
        if (c.serverRun()) {
            m().send(p, "land.owner-only");
            return;
        }
        plugin.accounts().async(() -> {
            if (!trade().offer(c.id(), p.getUniqueId(), Money.of(price))) {
                m().send(p, "land.changed");
                return;
            }
            m().send(p, "land.sale.offered", Placeholder.unparsed("price", money(price)),
                    Placeholder.unparsed("fee", money((long) Math.floor(price * plugin.fee(land.settings().saleFee())))));
        }, () -> m().send(p, "error"));
    }

    void unsell(Player p, Claim c) {
        plugin.accounts().async(() -> {
            trade().withdraw(c.id());
            m().send(p, "land.sale.withdrawn");
        }, () -> m().send(p, "error"));
    }

    /** Land for sale on every server. Land here can be bought by clicking. */
    void market(Player p) {
        plugin.accounts().async(() -> {
            List<Sale> sales = trade().forSale(20);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (sales.isEmpty()) {
                    m().send(p, "land.sale.none");
                    return;
                }
                m().send(p, "land.sale.title");
                for (Sale s : sales) {
                    Claim c = s.claim();
                    boolean here = c.server().equals(plugin.serverName());
                    m().send(p, here ? "land.sale.line" : "land.sale.line-elsewhere",
                            Placeholder.styling("buy", ClickEvent.runCommand(
                                    "/land buy " + c.id())),
                            Placeholder.unparsed("id", String.valueOf(c.id())),
                            Placeholder.unparsed("land", land.title(p, c)),
                            Placeholder.unparsed("price", money(s.price().amount())),
                            Placeholder.unparsed("width", Integer.toString(c.box().width())),
                            Placeholder.unparsed("length", Integer.toString(c.box().length())),
                            Placeholder.unparsed("x", Integer.toString((c.box().minX() + c.box().maxX()) / 2)),
                            Placeholder.unparsed("z", Integer.toString((c.box().minZ() + c.box().maxZ()) / 2)),
                            Placeholder.unparsed("world", c.box().world()),
                            Placeholder.unparsed("server", c.server()));
                }
            });
        }, () -> m().send(p, "error"));
    }

    /** Buys land that is for sale, on this server, after showing the price. */
    void buy(Player p, long claimId) {
        Claim c = land.get(claimId);
        if (c == null) {
            m().send(p, "land.sale.not-here");
            return;
        }
        plugin.accounts().async(() -> {
            Money price = trade().price(c.id());
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (price == null) {
                    m().send(p, "land.sale.gone");
                    return;
                }
                long tax = land.dailyTax(c, 1);
                List<Component> lines = List.of(
                        m().get(p, "land.sale.from", Placeholder.unparsed("player", String.valueOf(c.ownerName()))),
                        m().get(p, "land.buy.size", Placeholder.unparsed("width", Integer.toString(c.box().width())),
                                Placeholder.unparsed("length", Integer.toString(c.box().length())),
                                Placeholder.unparsed("area", Long.toString(c.box().area()))),
                        m().get(p, "land.buy.price", Placeholder.unparsed("price", money(price.amount()))),
                        m().get(p, "land.buy.tax", Placeholder.unparsed("tax", money(tax))));
                plugin.dialogs().confirm(p, m().get(p, "land.sale.buy-title"), null, lines,
                        m().get(p, "land.buy.confirm"), m().get(p, "cancel"), () -> plugin.accounts().async(() -> {
                            Status s = trade().buy(c, p.getUniqueId(), price, plugin.fee(land.settings().saleFee()),
                                    land.settings().maxClaims());
                            Claim fresh = s == Status.OK ? land.store().get(c.id()) : null;
                            Bukkit.getScheduler().runTask(plugin, () -> bought(p, c, s, fresh, price));
                        }, () -> m().send(p, "error")));
            });
        }, () -> m().send(p, "error"));
    }

    private void bought(Player p, Claim old, Status s, Claim fresh, Money price) {
        switch (s) {
            case OK -> {
                if (fresh != null) {
                    land.replace(fresh);
                }
                land.refreshBalance(p.getUniqueId());
                land.refreshBalance(old.owner());
                m().send(p, "land.sale.bought");
                Discord d = plugin.discord();
                if (d != null) {
                    d.landSale(String.valueOf(old.ownerName()), p.getName(), String.valueOf(old.name()),
                            old.box().width(), old.box().length(), price);
                }
                Player seller = Bukkit.getPlayer(old.owner());
                if (seller != null) {
                    m().send(seller, "land.sale.sold", Placeholder.unparsed("land", land.title(seller, old)),
                            Placeholder.unparsed("player", p.getName()),
                            Placeholder.unparsed("price", money(price.amount())));
                }
            }
            case NOT_ENOUGH -> m().send(p, "land.no-money");
            case INVALID -> m().send(p, "land.sale.own");
            case TOO_MUCH -> m().send(p, "land.too-many", Placeholder.unparsed("max",
                    Integer.toString(land.settings().maxClaims())));
            default -> m().send(p, "land.sale.gone");
        }
    }

    // --- Plots ----------------------------------------------------------------------------------------------

    /** Makes a plot from the two picked corners, heights included. */
    void createPlot(Player p, Claim c, long rent, String name) {
        int[][] corners = land.corners(p);
        if (corners == null) {
            m().send(p, "plot.pick");
            return;
        }
        String world = p.getWorld().getName();
        Plot plot = Plot.of(c.id(), name.isBlank() ? "#" + (land.plots(c.id()).size() + 1) : name, world,
                corners[0][0], corners[0][2], corners[0][1], corners[1][0], corners[1][2], corners[1][1],
                Money.of(rent));
        if (!plot.within(c.box())) {
            m().send(p, "plot.outside");
            return;
        }
        for (Plot other : land.plots(c.id())) {
            if (other.overlaps(plot)) {
                m().send(p, "plot.overlaps", Placeholder.unparsed("plot", other.name()));
                return;
            }
        }
        plugin.accounts().async(() -> {
            Plot made = trade().createPlot(plot);
            land.reloadPlots();
            Bukkit.getScheduler().runTask(plugin, () -> land.clearSelection(p));
            m().send(p, "plot.created", Placeholder.unparsed("plot", made.name()),
                    Placeholder.unparsed("size", (plot.maxX() - plot.minX() + 1) + "×" + (plot.maxY() - plot.minY() + 1)
                            + "×" + (plot.maxZ() - plot.minZ() + 1)),
                    Placeholder.unparsed("rent", money(rent)));
        }, () -> m().send(p, "error"));
    }

    void deletePlot(Player p, Plot plot) {
        if (plot.rented(System.currentTimeMillis())) {
            m().send(p, "plot.still-rented", Placeholder.unparsed("plot", plot.name()));
            return;
        }
        plugin.accounts().async(() -> {
            boolean gone = trade().deletePlot(plot.id());
            land.reloadPlots();
            m().send(p, gone ? "plot.deleted" : "plot.still-rented", Placeholder.unparsed("plot", plot.name()));
        }, () -> m().send(p, "error"));
    }

    /** Rents the plot the player stands in, or pays more days of their own. */
    void rent(Player p, Plot plot, int days) {
        long now = System.currentTimeMillis();
        boolean mine = p.getUniqueId().equals(plot.tenant()) && plot.rented(now);
        if (!mine && plot.rented(now)) {
            m().send(p, "plot.taken", Placeholder.unparsed("player", String.valueOf(plot.tenantName())));
            return;
        }
        long from = mine ? plot.paidUntil() : now;
        if (from + days * Land.DAY - now > land.settings().maxRentDays() * Land.DAY) {
            m().send(p, "plot.too-far", Placeholder.unparsed("days", Integer.toString(land.settings().maxRentDays())));
            return;
        }
        long total = Math.multiplyExact(plot.rent().amount(), days);
        SimpleDateFormat f = new SimpleDateFormat("yyyy/MM/dd HH:mm");
        List<Component> lines = new ArrayList<>();
        lines.add(m().get(p, "plot.rent.line", Placeholder.unparsed("rent", money(plot.rent().amount())),
                Placeholder.unparsed("days", Integer.toString(days)), Placeholder.unparsed("total", money(total))));
        lines.add(m().get(p, "plot.rent.until", Placeholder.unparsed("until",
                f.format(new Date(from + days * Land.DAY)))));
        lines.add(m().get(p, "plot.rent.no-refund"));
        plugin.dialogs().confirm(p, m().get(p, mine ? "plot.rent.more-title" : "plot.rent.title",
                Placeholder.unparsed("plot", plot.name())), null, lines, m().get(p, "plot.rent.confirm"),
                m().get(p, "cancel"), () -> plugin.accounts().async(() -> {
                    Status s = trade().rent(plot, p.getUniqueId(), days, System.currentTimeMillis());
                    if (s == Status.OK) {
                        land.reloadPlots();
                        land.refreshBalance(p.getUniqueId());
                        Claim c = land.get(plot.claimId());
                        if (c != null) {
                            land.refreshBalance(c.owner());
                        }
                    }
                    m().send(p, switch (s) {
                        case OK -> "plot.rented";
                        case NOT_ENOUGH -> "land.no-money";
                        case INVALID -> "plot.own";
                        default -> "land.changed";
                    }, Placeholder.unparsed("plot", plot.name()));
                }, () -> m().send(p, "error")));
    }

    void leave(Player p, Plot plot) {
        if (!p.getUniqueId().equals(plot.tenant())) {
            m().send(p, "plot.not-yours");
            return;
        }
        plugin.dialogs().confirm(p, m().get(p, "plot.leave.title", Placeholder.unparsed("plot", plot.name())), null,
                List.of(m().get(p, "plot.rent.no-refund")), m().get(p, "plot.leave.confirm"), m().get(p, "cancel"),
                () -> plugin.accounts().async(() -> {
                    boolean done = trade().vacate(plot);
                    land.reloadPlots();
                    m().send(p, done ? "plot.left" : "land.changed", Placeholder.unparsed("plot", plot.name()));
                }, () -> m().send(p, "error")));
    }

    /** The plots of the land you stand on, and the plots you rent anywhere. */
    void list(Player p) {
        Claim here = land.at(p.getLocation());
        List<Plot> onLand = here == null ? List.of() : land.plots(here.id());
        plugin.accounts().async(() -> {
            List<Plot> mine = trade().rentedBy(p.getUniqueId());
            long now = System.currentTimeMillis();
            SimpleDateFormat f = new SimpleDateFormat("MM/dd HH:mm");
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (here != null) {
                    m().send(p, "plot.list.here", Placeholder.unparsed("land", land.title(p, here)));
                    if (onLand.isEmpty()) {
                        m().send(p, "plot.list.empty");
                    }
                    for (Plot plot : onLand) {
                        line(p, plot, now, f);
                    }
                }
                m().send(p, "plot.list.mine");
                if (mine.isEmpty()) {
                    m().send(p, "plot.list.empty");
                }
                for (Plot plot : mine) {
                    line(p, plot, now, f);
                }
            });
        }, () -> m().send(p, "error"));
    }

    private void line(Player p, Plot plot, long now, SimpleDateFormat f) {
        boolean rented = plot.rented(now);
        m().send(p, rented ? "plot.list.rented" : "plot.list.free",
                Placeholder.unparsed("plot", plot.name()),
                Placeholder.unparsed("rent", money(plot.rent().amount())),
                Placeholder.unparsed("player", String.valueOf(plot.tenantName())),
                Placeholder.unparsed("until", f.format(new Date(plot.paidUntil()))),
                Placeholder.unparsed("x", Integer.toString(plot.minX())),
                Placeholder.unparsed("y", Integer.toString(plot.minY())),
                Placeholder.unparsed("z", Integer.toString(plot.minZ())));
    }

    Plot plotAt(Location l) {
        return land.plotAt(l);
    }
}
