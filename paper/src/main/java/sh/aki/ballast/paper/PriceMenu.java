package sh.aki.ballast.paper;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.market.PriceHistory;

/** A bar chart of what an item sold for: nine days or nine weeks, five rows high. */
final class PriceMenu {

    private static final int COLUMNS = 9;
    private static final int ROWS = 5;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MM/dd");

    private final BallastPlugin plugin;
    private final PriceHistory history;

    PriceMenu(BallastPlugin plugin) {
        this.plugin = plugin;
        this.history = new PriceHistory(plugin.accounts().store(), java.time.ZoneId.systemDefault(),
                plugin.auctions() != null);
    }

    void open(Player p, ItemStack item, boolean weeks) {
        ItemStack shown = item.clone();
        shown.setAmount(1);
        String key = Items.key(shown);
        plugin.accounts().async(() -> {
            List<PriceHistory.Point> points = history.history(key, COLUMNS, weeks ? 7 : 1);
            List<PriceHistory.Point> month = history.history(key, 1, 30);
            Bukkit.getScheduler().runTask(plugin, () -> draw(p, shown, weeks, points, month.getFirst()));
        }, () -> plugin.messages().send(p, "error"));
    }

    private void draw(Player p, ItemStack item, boolean weeks, List<PriceHistory.Point> points,
            PriceHistory.Point month) {
        Messages m = plugin.messages();
        Accounts a = plugin.accounts();
        Menu menu = new Menu(6, m.get(p, "price.title", Placeholder.unparsed("item", Items.name(item))));
        double max = points.stream().filter(x -> x.sold() > 0).mapToDouble(PriceHistory.Point::unit).max().orElse(0);
        for (int col = 0; col < COLUMNS; col++) {
            PriceHistory.Point pt = points.get(col);
            boolean any = pt.sold() > 0;
            int height = any && max > 0 ? Math.max(1, (int) Math.round(pt.unit() / max * ROWS)) : 0;
            String when = weeks ? m.raw(m.language(p), "price.week").replace("<date>", pt.from().format(DAY))
                    : pt.from().format(DAY);
            List<Component> lore = new ArrayList<>();
            if (any) {
                lore.add(m.get(p, "price.unit", Placeholder.unparsed("price", a.currency().format(pt.unit()))));
                lore.add(m.get(p, "price.sold", Placeholder.unparsed("count", Long.toString(pt.sold())),
                        Placeholder.unparsed("money", a.format(Money.of(pt.money())))));
            } else {
                lore.add(m.get(p, "price.none"));
            }
            for (int row = 0; row < ROWS; row++) {
                int level = ROWS - row;
                Material type = level <= height ? (level == height ? Material.LIME_STAINED_GLASS_PANE
                        : Material.GREEN_STAINED_GLASS_PANE)
                        : row == ROWS - 1 ? Material.GRAY_STAINED_GLASS_PANE : Material.AIR;
                if (type != Material.AIR) {
                    menu.set(row * COLUMNS + col, MarketMenu.button(type, Component.text(when),
                            lore.toArray(Component[]::new)), null);
                }
            }
        }
        menu.set(45, MarketMenu.button(Material.ARROW, m.get(p, "menu.back")),
                c -> new MarketMenu(plugin).browse(p, MarketMenu.View.FIRST));
        menu.set(47, MarketMenu.button(Material.CLOCK, m.get(p, weeks ? "price.by-week" : "price.by-day"),
                m.get(p, "price.switch")), c -> open(p, item, !weeks));
        List<Component> summary = new ArrayList<>();
        summary.add(month.sold() > 0
                ? m.get(p, "price.month", Placeholder.unparsed("price", a.currency().format(month.unit())),
                        Placeholder.unparsed("count", Long.toString(month.sold())))
                : m.get(p, "price.month-none"));
        ItemStack icon = item.clone();
        icon.editMeta(meta -> meta.lore(summary.stream().map(MarketMenu::plain).toList()));
        menu.set(49, icon, null);
        menu.set(51, MarketMenu.button(Material.SPYGLASS, m.get(p, "price.listings")),
                c -> new MarketMenu(plugin).browse(p, new MarketMenu.View(0, sh.aki.ballast.core.market.MarketStore
                        .Sort.CHEAPEST, Items.key(item), null)));
        p.openInventory(menu.getInventory());
    }
}
