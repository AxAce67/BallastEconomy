package sh.aki.ballast.paper;

import io.papermc.paper.registry.data.dialog.input.DialogInput;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.Status;
import sh.aki.ballast.core.market.BuyOrder;
import sh.aki.ballast.core.market.OrderStore;

/** Buy orders: ask for an item at a price, and anyone who has it can sell into the order from the menu. */
final class Orders {

    record Settings(int days, int maxOrders) {
    }

    private static final int PAGE = 45;
    private static final int MAX_QUANTITY = 100_000;

    private final BallastPlugin plugin;
    private final OrderStore store;
    private volatile Settings settings;

    Orders(BallastPlugin plugin, OrderStore store, Settings settings) {
        this.plugin = plugin;
        this.store = store;
        this.settings = settings;
    }

    void settings(Settings settings) {
        this.settings = settings;
    }

    // --- Placing ----------------------------------------------------------------------------------------------

    /** Asks for the price and quantity of the item in the player's hand. */
    void placeForm(Player player) {
        Messages m = plugin.messages();
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) {
            m.send(player, "market.hold-item");
            return;
        }
        ItemStack template = hand.clone();
        template.setAmount(1);
        plugin.accounts().async(() -> {
            double recent = plugin.market().store().recentUnitPrice(Items.key(template), 10);
            Bukkit.getScheduler().runTask(plugin, () -> {
                List<Component> lines = new ArrayList<>();
                if (recent > 0) {
                    lines.add(m.get(player, "market.sell.recent", Placeholder.unparsed("amount",
                            plugin.accounts().currency().format(recent))));
                }
                lines.add(m.get(player, "order.place.hint", Placeholder.unparsed("days",
                        Integer.toString(settings.days()))));
                List<DialogInput> inputs = List.of(
                        DialogInput.text("unit", m.get(player, "order.place.unit"))
                                .initial(recent > 0 ? Long.toString(Math.max(1, Math.round(recent))) : "")
                                .maxLength(15).build(),
                        DialogInput.text("quantity", m.get(player, "order.place.quantity"))
                                .initial(Integer.toString(template.getMaxStackSize())).maxLength(6).build());
                plugin.dialogs().form(player, m.get(player, "order.place.title"), template, lines, inputs,
                        m.get(player, "order.place.confirm"), m.get(player, "cancel"), r -> {
                            long unit = Market.parseMoney(r.getText("unit"));
                            long quantity = Market.parseMoney(r.getText("quantity"));
                            if (unit < 1 || quantity < 1 || quantity > MAX_QUANTITY) {
                                m.send(player, "order.place.bad");
                                return;
                            }
                            place(player, template, (int) quantity, unit);
                        });
            });
        }, () -> m.send(player, "error"));
    }

    void place(Player player, ItemStack template, int quantity, long unit) {
        Messages m = plugin.messages();
        Accounts a = plugin.accounts();
        Settings s = settings;
        UUID id = player.getUniqueId();
        ItemStack one = template.clone();
        one.setAmount(1);
        long expires = System.currentTimeMillis() + s.days() * 86_400_000L;
        a.async(() -> {
            if (store.count(id) >= s.maxOrders()) {
                m.send(player, "order.too-many", Placeholder.unparsed("max", Integer.toString(s.maxOrders())));
                return;
            }
            OrderStore.Placed r = store.place(id, Items.encode(one), Items.key(one), Items.name(one), quantity,
                    Money.of(unit), expires, plugin.serverName());
            switch (r.status()) {
                case OK -> {
                    a.refresh(id);
                    m.send(player, "order.placed", Placeholder.component("item", Items.shown(one)),
                            Placeholder.unparsed("count", Integer.toString(quantity)),
                            Placeholder.unparsed("price", a.format(Money.of(unit))),
                            Placeholder.unparsed("total", a.format(Money.of(unit * quantity))));
                }
                case NOT_ENOUGH -> m.send(player, "pay.not-enough", Placeholder.unparsed("balance",
                        a.format(a.balance(id).orElse(Money.ZERO))));
                default -> m.send(player, "order.place.bad");
            }
        }, () -> m.send(player, "error"));
    }

    // --- The menu ---------------------------------------------------------------------------------------------

    void menu(Player player, int page, String key, boolean mine) {
        plugin.accounts().async(() -> {
            List<BuyOrder> found = mine ? store.mine(player.getUniqueId()) : store.open(key, page * PAGE, PAGE + 1);
            Bukkit.getScheduler().runTask(plugin, () -> show(player, page, key, mine, found));
        }, () -> plugin.messages().send(player, "error"));
    }

    private void show(Player player, int page, String key, boolean mine, List<BuyOrder> found) {
        Messages m = plugin.messages();
        Accounts a = plugin.accounts();
        Menu menu = new Menu(6, m.get(player, mine ? "order.mine" : "order.title"));
        for (int i = 0; i < Math.min(PAGE, found.size()); i++) {
            BuyOrder o = found.get(i);
            boolean own = o.buyer().equals(player.getUniqueId());
            ItemStack icon = Items.icon(o.item(), o.name());
            icon.setAmount(Math.max(1, Math.min(o.remaining(), icon.getMaxStackSize())));
            icon.editMeta(meta -> {
                List<Component> lore = new ArrayList<>();
                lore.add(MarketMenu.plain(m.get(player, "order.icon.price",
                        Placeholder.unparsed("price", a.format(o.unit())))));
                lore.add(MarketMenu.plain(m.get(player, "order.icon.left",
                        Placeholder.unparsed("left", Integer.toString(o.remaining())),
                        Placeholder.unparsed("count", Integer.toString(o.quantity())))));
                lore.add(MarketMenu.plain(m.get(player, "order.icon.buyer",
                        Placeholder.unparsed("player", String.valueOf(o.buyerName())))));
                lore.add(MarketMenu.plain(m.get(player, own ? "market.click.cancel" : "order.icon.click")));
                meta.lore(lore);
            });
            menu.set(i, icon, c -> {
                player.closeInventory();
                if (own) {
                    cancel(player, o);
                } else {
                    fillForm(player, o);
                }
            });
        }
        if (!mine && page > 0) {
            menu.set(45, MarketMenu.button(Material.ARROW, m.get(player, "menu.previous")),
                    c -> menu(player, page - 1, key, false));
        }
        if (!mine && found.size() > PAGE) {
            menu.set(53, MarketMenu.button(Material.ARROW, m.get(player, "menu.next")),
                    c -> menu(player, page + 1, key, false));
        }
        if (mine || key != null) {
            menu.set(45, MarketMenu.button(Material.ARROW, m.get(player, "menu.back")),
                    c -> menu(player, 0, null, false));
        } else {
            menu.set(47, MarketMenu.button(Material.SPYGLASS, m.get(player, "market.filter.hand"),
                    m.get(player, "order.filter.hint")), c -> {
                        ItemStack hand = player.getInventory().getItemInMainHand();
                        if (hand.getType().isAir()) {
                            m.send(player, "market.hold-item");
                            return;
                        }
                        menu(player, 0, Items.key(hand), false);
                    });
        }
        menu.set(48, MarketMenu.button(Material.WRITABLE_BOOK, m.get(player, "order.place"),
                m.get(player, "order.place.hint-menu")), c -> {
                    player.closeInventory();
                    placeForm(player);
                });
        menu.set(49, MarketMenu.button(Material.GOLD_INGOT, m.get(player, "market.title")),
                c -> new MarketMenu(plugin).browse(player, MarketMenu.View.FIRST));
        if (!mine) {
            menu.set(50, MarketMenu.button(Material.CHEST, m.get(player, "order.mine")),
                    c -> menu(player, 0, null, true));
        }
        menu.set(51, MarketMenu.button(Material.ENDER_CHEST, m.get(player, "mail.title")),
                c -> new MarketMenu(plugin).mailbox(player));
        player.openInventory(menu.getInventory());
    }

    // --- Selling into an order --------------------------------------------------------------------------------

    private void fillForm(Player player, BuyOrder o) {
        Messages m = plugin.messages();
        Accounts a = plugin.accounts();
        ItemStack item = Items.decodeOrNull(o.item());
        if (item == null) {
            m.send(player, "market.unreadable");
            return;
        }
        int have = Shops.count(player.getInventory(), item);
        int max = Math.min(have, o.remaining());
        if (max < 1) {
            m.send(player, "order.fill.none", Placeholder.component("item", Items.shown(item)));
            return;
        }
        double fee = plugin.market().salesFee();
        List<Component> lines = List.of(
                m.get(player, "order.icon.price", Placeholder.unparsed("price", a.format(o.unit()))),
                m.get(player, "order.fill.have", Placeholder.unparsed("count", Integer.toString(have)),
                        Placeholder.unparsed("sales", Market.percent(fee))));
        List<DialogInput> inputs = max == 1 ? List.of() : List.of(DialogInput.numberRange("count",
                m.get(player, "order.fill.count"), 1, max).step(1f).initial((float) max).labelFormat("%s: %s")
                .build());
        plugin.dialogs().form(player, m.get(player, "order.fill.title"), item, lines, inputs,
                m.get(player, "order.fill.confirm"), m.get(player, "cancel"), r -> {
                    Float count = r.getFloat("count");
                    fill(player, o, count == null ? 1 : Math.round(count));
                });
    }

    /**
     * Sells from the player's inventory into an order. The items are taken first, on the main thread, so they
     * can't also be dropped or sold elsewhere while the database works; they come back if the order can't take them.
     */
    void fill(Player player, BuyOrder o, int count) {
        Messages m = plugin.messages();
        Accounts a = plugin.accounts();
        ItemStack item = Items.decode(o.item());
        if (count < 1 || Shops.count(player.getInventory(), item) < count) {
            m.send(player, "shop.changed");
            return;
        }
        List<ItemStack> taken = new ArrayList<>();
        for (int left = count; left > 0; ) {
            ItemStack part = item.clone();
            part.setAmount(Math.min(left, item.getMaxStackSize()));
            player.getInventory().removeItem(part.clone());
            taken.add(part);
            left -= part.getAmount();
        }
        List<String> encoded = taken.stream().map(Items::encode).toList();
        UUID me = player.getUniqueId();
        double fee = plugin.market().salesFee();
        a.async(() -> {
            OrderStore.Filled r = store.fill(o.id(), me, count, encoded, fee);
            if (r.status() != Status.OK) {
                for (ItemStack i : taken) {
                    plugin.market().giveBack(me, i);
                }
                m.send(player, switch (r.status()) {
                    case INVALID -> "order.fill.own";
                    case TOO_MUCH -> "order.fill.less";
                    default -> "order.gone";
                });
                return;
            }
            long total = o.unit().amount() * count;
            Money got = Money.of(total - Money.cut(total, fee));
            a.refresh(me);
            Component what = Items.shown(o.item(), o.name(), count);
            m.send(player, "order.fill.done", Placeholder.component("item", what),
                    Placeholder.unparsed("price", a.format(got)));
            Player buyer = Bukkit.getPlayer(o.buyer());
            if (buyer != null) {
                m.send(buyer, "order.filled", Placeholder.component("item", what),
                        Placeholder.unparsed("player", player.getName()));
                Bukkit.getScheduler().runTask(plugin, () -> plugin.market().deliver(buyer));
            }
        }, () -> {
            for (ItemStack i : taken) {
                plugin.market().giveBack(me, i);
            }
            m.send(player, "error");
        });
    }

    private void cancel(Player player, BuyOrder o) {
        Messages m = plugin.messages();
        Accounts a = plugin.accounts();
        plugin.dialogs().confirm(player, m.get(player, "order.cancel.title"), Items.icon(o.item(), o.name()),
                List.of(m.get(player, "order.cancel.refund", Placeholder.unparsed("price",
                        a.format(Money.of(o.unit().amount() * o.remaining()))))),
                m.get(player, "market.cancel.confirm"), m.get(player, "cancel"), () -> a.async(() -> {
                    if (store.cancel(o.id(), player.getUniqueId())) {
                        a.refresh(player.getUniqueId());
                        m.send(player, "order.cancelled");
                    } else {
                        m.send(player, "order.gone");
                    }
                }, () -> m.send(player, "error")));
    }

    /** Closes orders past their time (from any server) and tells buyers who are here. Worker thread. */
    void expire() throws SQLException {
        for (BuyOrder o : store.expire(100)) {
            plugin.accounts().refresh(o.buyer());
            Player buyer = Bukkit.getPlayer(o.buyer());
            if (buyer != null) {
                plugin.messages().send(buyer, "order.expired", Placeholder.component("item", Items.shown(o.item(), o.name(), 0)));
            }
        }
    }
}
