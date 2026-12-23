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
import org.bukkit.inventory.PlayerInventory;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.Status;
import sh.aki.ballast.core.market.Auction;
import sh.aki.ballast.core.market.AuctionStore;

/** Auctions: start one from the item in your hand, bid from the menu, and the winner gets it by mail. */
final class Auctions {

    record Settings(int defaultHours, int maxHours, double minIncrease, int extendSeconds, int maxAuctions) {
    }

    private static final int PAGE = 45;

    private final BallastPlugin plugin;
    private final AuctionStore store;
    private volatile Settings settings;

    Auctions(BallastPlugin plugin, AuctionStore store, Settings settings) {
        this.plugin = plugin;
        this.store = store;
        this.settings = settings;
    }

    void settings(Settings settings) {
        this.settings = settings;
    }

    int defaultHours() {
        return settings.defaultHours();
    }

    // --- Starting ---------------------------------------------------------------------------------------------

    void startForm(Player player) {
        Messages m = plugin.messages();
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) {
            m.send(player, "market.hold-item");
            return;
        }
        ItemStack shown = hand.clone();
        Settings s = settings;
        List<DialogInput> inputs = new ArrayList<>();
        inputs.add(DialogInput.text("price", m.get(player, "auction.start.price")).maxLength(15).build());
        if (s.maxHours() > 1) {
            inputs.add(DialogInput.numberRange("hours", m.get(player, "auction.start.hours"), 1, s.maxHours())
                    .step(1f).initial((float) Math.min(s.defaultHours(), s.maxHours())).labelFormat("%s: %s")
                    .build());
        }
        if (shown.getAmount() > 1) {
            inputs.add(DialogInput.numberRange("amount", m.get(player, "market.sell.amount"), 1, shown.getAmount())
                    .step(1f).initial((float) shown.getAmount()).labelFormat("%s: %s").build());
        }
        List<Component> lines = List.of(m.get(player, "auction.start.hint",
                Placeholder.unparsed("sales", Market.percent(plugin.market().salesFee()))));
        plugin.dialogs().form(player, m.get(player, "auction.start.title"), shown, lines, inputs,
                m.get(player, "auction.start.confirm"), m.get(player, "cancel"), r -> {
                    long price = Market.parseMoney(r.getText("price"));
                    Float hours = r.getFloat("hours");
                    Float amount = r.getFloat("amount");
                    if (price < 1) {
                        m.send(player, "market.sell.bad-price");
                        return;
                    }
                    start(player, shown, amount == null ? shown.getAmount() : Math.round(amount), price,
                            hours == null ? s.defaultHours() : Math.round(hours));
                });
    }

    /** Takes {@code count} of the item from the player's hand and starts an auction. */
    void start(Player player, ItemStack expected, int count, long price, int hours) {
        Messages m = plugin.messages();
        PlayerInventory inv = player.getInventory();
        ItemStack hand = inv.getItemInMainHand();
        if (!hand.isSimilar(expected) || hand.getAmount() < count || count < 1) {
            m.send(player, "market.sell.changed");
            return;
        }
        ItemStack item = hand.clone();
        item.setAmount(count);
        if (hand.getAmount() == count) {
            inv.setItemInMainHand(null);
        } else {
            hand.setAmount(hand.getAmount() - count);
        }
        Settings s = settings;
        int h = Math.max(1, Math.min(hours, s.maxHours()));
        long ends = System.currentTimeMillis() + h * 3_600_000L;
        UUID id = player.getUniqueId();
        Market market = plugin.market();
        plugin.accounts().async(() -> {
            if (store.count(id) >= s.maxAuctions()) {
                market.giveBack(id, item);
                m.send(player, "auction.too-many", Placeholder.unparsed("max", Integer.toString(s.maxAuctions())));
                return;
            }
            store.start(id, Items.encode(item), Items.key(item), Items.name(item), count, Money.of(price), ends,
                    plugin.serverName());
            m.send(player, "auction.started", Placeholder.component("item", Items.shown(item).append(Component.text(" ×" + count))),
                    Placeholder.unparsed("price", plugin.accounts().format(Money.of(price))),
                    Placeholder.unparsed("hours", Integer.toString(h)));
        }, () -> {
            market.giveBack(id, item);
            m.send(player, "error");
        });
    }

    // --- Browsing and bidding ---------------------------------------------------------------------------------

    void menu(Player player, int page, boolean mine) {
        Messages m = plugin.messages();
        plugin.accounts().async(() -> {
            List<Auction> found = mine ? store.mine(player.getUniqueId()) : store.open(page * PAGE, PAGE + 1);
            Bukkit.getScheduler().runTask(plugin, () -> show(player, page, mine, found));
        }, () -> m.send(player, "error"));
    }

    private void show(Player player, int page, boolean mine, List<Auction> found) {
        Messages m = plugin.messages();
        Menu menu = new Menu(6, m.get(player, mine ? "auction.mine" : "auction.title"));
        for (int i = 0; i < Math.min(PAGE, found.size()); i++) {
            Auction a = found.get(i);
            boolean own = a.seller().equals(player.getUniqueId());
            menu.set(i, icon(player, a, own), c -> {
                if (own && a.bidder() == null) {
                    player.closeInventory();
                    cancel(player, a);
                } else if (!own && !player.getUniqueId().equals(a.bidder())) {
                    player.closeInventory();
                    bidForm(player, a);
                }
            });
        }
        if (!mine && page > 0) {
            menu.set(45, MarketMenu.button(Material.ARROW, m.get(player, "menu.previous")),
                    c -> menu(player, page - 1, false));
        }
        if (!mine && found.size() > PAGE) {
            menu.set(53, MarketMenu.button(Material.ARROW, m.get(player, "menu.next")),
                    c -> menu(player, page + 1, false));
        }
        if (mine) {
            menu.set(45, MarketMenu.button(Material.ARROW, m.get(player, "menu.back")), c -> menu(player, 0, false));
        }
        menu.set(48, MarketMenu.button(Material.EMERALD, m.get(player, "auction.start"),
                m.get(player, "auction.start.hint-menu")), c -> {
                    player.closeInventory();
                    startForm(player);
                });
        menu.set(49, MarketMenu.button(Material.GOLD_INGOT, m.get(player, "market.title")),
                c -> new MarketMenu(plugin).browse(player, MarketMenu.View.FIRST));
        if (!mine) {
            menu.set(50, MarketMenu.button(Material.CHEST, m.get(player, "auction.mine")), c -> menu(player, 0, true));
        }
        menu.set(51, MarketMenu.button(Material.ENDER_CHEST, m.get(player, "mail.title")),
                c -> new MarketMenu(plugin).mailbox(player));
        player.openInventory(menu.getInventory());
    }

    private ItemStack icon(Player player, Auction a, boolean own) {
        Messages m = plugin.messages();
        Accounts acc = plugin.accounts();
        ItemStack icon = Items.icon(a.item(), a.name());
        icon.editMeta(meta -> {
            List<Component> lore = new ArrayList<>();
            if (meta.lore() != null) {
                lore.addAll(meta.lore());
                lore.add(Component.empty());
            }
            if (a.bid() == null) {
                lore.add(MarketMenu.plain(m.get(player, "auction.icon.start",
                        Placeholder.unparsed("price", acc.format(a.start())))));
            } else {
                lore.add(MarketMenu.plain(m.get(player, "auction.icon.bid",
                        Placeholder.unparsed("price", acc.format(a.bid())),
                        Placeholder.unparsed("player", String.valueOf(a.bidderName())))));
            }
            lore.add(MarketMenu.plain(m.get(player, "auction.icon.seller",
                    Placeholder.unparsed("player", String.valueOf(a.sellerName())))));
            lore.add(MarketMenu.plain(m.get(player, "auction.icon.left",
                    Placeholder.unparsed("time", left(player, a.ends())))));
            String click = own ? (a.bidder() == null ? "market.click.cancel" : "auction.icon.yours")
                    : player.getUniqueId().equals(a.bidder()) ? "auction.icon.leading" : "auction.icon.click";
            lore.add(MarketMenu.plain(m.get(player, click)));
            meta.lore(lore);
        });
        return icon;
    }

    private void bidForm(Player player, Auction a) {
        Messages m = plugin.messages();
        Accounts acc = plugin.accounts();
        ItemStack item = Items.decodeOrNull(a.item());
        if (item == null) {
            m.send(player, "market.unreadable");
            return;
        }
        long minimum = a.minimumBid(settings.minIncrease());
        List<Component> lines = new ArrayList<>();
        lines.add(a.bid() == null
                ? m.get(player, "auction.icon.start", Placeholder.unparsed("price", acc.format(a.start())))
                : m.get(player, "auction.icon.bid", Placeholder.unparsed("price", acc.format(a.bid())),
                        Placeholder.unparsed("player", String.valueOf(a.bidderName()))));
        lines.add(m.get(player, "auction.bid.minimum", Placeholder.unparsed("price", acc.format(Money.of(minimum)))));
        lines.add(m.get(player, "auction.bid.hold"));
        plugin.dialogs().form(player, m.get(player, "auction.bid.title"), item, lines,
                List.of(DialogInput.text("bid", m.get(player, "auction.bid.amount")).initial(Long.toString(minimum))
                        .maxLength(15).build()),
                m.get(player, "auction.bid.confirm"), m.get(player, "cancel"), r -> {
                    long amount = Market.parseMoney(r.getText("bid"));
                    if (amount < 1) {
                        m.send(player, "market.sell.bad-price");
                        return;
                    }
                    bid(player, a.id(), amount);
                });
    }

    void bid(Player player, long id, long amount) {
        Messages m = plugin.messages();
        Accounts acc = plugin.accounts();
        Settings s = settings;
        UUID me = player.getUniqueId();
        acc.async(() -> {
            AuctionStore.Bid r = store.bid(id, me, Money.of(amount), s.minIncrease(), s.extendSeconds() * 1000L);
            Auction a = r.auction();
            switch (r.status()) {
                case OK -> {
                    acc.refresh(me);
                    Component what = Items.shown(a.item(), a.name(), a.amount());
                    m.send(player, "auction.bid.done", Placeholder.component("item", what),
                            Placeholder.unparsed("price", acc.format(Money.of(amount))));
                    if (a.bidder() != null) {
                        acc.refresh(a.bidder());
                        Player before = Bukkit.getPlayer(a.bidder());
                        if (before != null) {
                            m.send(before, "auction.outbid", Placeholder.component("item", what));
                        }
                    }
                    Player seller = Bukkit.getPlayer(a.seller());
                    if (seller != null) {
                        m.send(seller, "auction.new-bid", Placeholder.component("item", what),
                                Placeholder.unparsed("price", acc.format(Money.of(amount))),
                                Placeholder.unparsed("player", player.getName()));
                    }
                }
                case TOO_MUCH -> m.send(player, "auction.bid.low", Placeholder.unparsed("price",
                        acc.format(Money.of(r.minimum()))));
                case NOT_ENOUGH -> m.send(player, "pay.not-enough", Placeholder.unparsed("balance",
                        acc.format(acc.balance(me).orElse(Money.ZERO))));
                case INVALID -> m.send(player, a != null && a.seller().equals(me) ? "market.buy.own"
                        : "auction.bid.leading");
                default -> m.send(player, "auction.over");
            }
        }, () -> m.send(player, "error"));
    }

    private void cancel(Player player, Auction a) {
        Messages m = plugin.messages();
        plugin.dialogs().confirm(player, m.get(player, "auction.cancel.title"), Items.icon(a.item(), a.name()), List.of(),
                m.get(player, "market.cancel.confirm"), m.get(player, "cancel"), () -> plugin.accounts().async(() -> {
                    if (store.cancel(a.id(), player.getUniqueId())) {
                        m.send(player, "market.cancel.done");
                        Bukkit.getScheduler().runTask(plugin, () -> plugin.market().deliver(player));
                    } else {
                        m.send(player, "auction.cancel.has-bids");
                    }
                }, () -> m.send(player, "error")));
    }

    // --- Ending -----------------------------------------------------------------------------------------------

    /** Ends auctions past their time (from any server) and tells the players who are here. Worker thread. */
    void settle() throws SQLException {
        Messages m = plugin.messages();
        Accounts acc = plugin.accounts();
        double fee = plugin.market().salesFee();
        for (Auction a : store.settle(fee, 100)) {
            Component what = Items.shown(a.item(), a.name(), a.amount());
            Player seller = Bukkit.getPlayer(a.seller());
            if ("SOLD".equals(a.status())) {
                acc.refresh(a.seller());
                Discord d = plugin.discord();
                if (d != null) {
                    d.auction(String.valueOf(a.sellerName()), String.valueOf(a.bidderName()),
                            a.key(), a.name(), a.amount(), a.bid());
                }
                long got = a.bid().amount() - Money.cut(a.bid().amount(), fee);
                if (seller != null) {
                    m.send(seller, "auction.sold", Placeholder.component("item", what),
                            Placeholder.unparsed("price", acc.format(Money.of(got))));
                }
                Player winner = Bukkit.getPlayer(a.bidder());
                if (winner != null) {
                    m.send(winner, "auction.won", Placeholder.component("item", what),
                            Placeholder.unparsed("price", acc.format(a.bid())));
                    Bukkit.getScheduler().runTask(plugin, () -> plugin.market().deliver(winner));
                }
            } else if (seller != null) {
                m.send(seller, "auction.unsold", Placeholder.component("item", what));
                Bukkit.getScheduler().runTask(plugin, () -> plugin.market().deliver(seller));
            }
        }
    }

    private String left(Player player, long ends) {
        long s = Math.max(0, (ends - System.currentTimeMillis()) / 1000);
        Messages m = plugin.messages();
        if (s >= 3600) {
            return m.raw(m.language(player), "time.hours").replace("<h>", Long.toString(s / 3600))
                    .replace("<m>", Long.toString(s % 3600 / 60));
        }
        if (s >= 60) {
            return m.raw(m.language(player), "time.minutes").replace("<m>", Long.toString(s / 60));
        }
        return m.raw(m.language(player), "time.seconds").replace("<s>", Long.toString(s));
    }
}
