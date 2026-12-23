package sh.aki.ballast.paper;

import io.papermc.paper.registry.data.dialog.input.DialogInput;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import sh.aki.ballast.core.Account;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.Status;
import sh.aki.ballast.core.market.Listing;
import sh.aki.ballast.core.market.Mail;
import sh.aki.ballast.core.market.MarketStore;

/**
 * Selling, buying and the mailbox. Items leave the player before the listing is saved and come back if saving
 * fails, so a failure can cost a listing but never copy an item.
 */
final class Market {

    record Settings(double listingFee, double salesFee, int days, int maxListings) {
    }

    private final BallastPlugin plugin;
    private final MarketStore store;
    private volatile Settings settings;

    Market(BallastPlugin plugin, MarketStore store, Settings settings) {
        this.plugin = plugin;
        this.store = store;
        this.settings = settings;
    }

    MarketStore store() {
        return store;
    }

    Settings settings() {
        return settings;
    }

    void settings(Settings settings) {
        this.settings = settings;
    }

    long listingFee(long price) {
        return Money.cut(price, listingShare());
    }

    /** The listing fee share as it is now, with tuning. */
    double listingShare() {
        return plugin.fee(settings.listingFee());
    }

    /** The sales fee share as it is now, with tuning; also used by auctions, orders and shops. */
    double salesFee() {
        return plugin.fee(settings.salesFee());
    }

    // --- Selling ----------------------------------------------------------------------------------------------

    /** Asks for the price (and how many) of the item in the player's hand. */
    void sell(Player player) {
        Messages m = plugin.messages();
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) {
            m.send(player, "market.hold-item");
            return;
        }
        ItemStack shown = hand.clone();
        plugin.accounts().async(() -> {
            double unit = store.recentUnitPrice(Items.key(shown), 10);
            Bukkit.getScheduler().runTask(plugin, () -> sellForm(player, shown, unit));
        }, () -> m.send(player, "error"));
    }

    private void sellForm(Player player, ItemStack shown, double unit) {
        Messages m = plugin.messages();
        Accounts a = plugin.accounts();
        List<Component> lines = new ArrayList<>();
        if (unit > 0) {
            lines.add(m.get(player, "market.sell.recent", Placeholder.unparsed("amount", a.currency().format(unit))));
        }
        lines.add(m.get(player, "market.sell.fees",
                Placeholder.unparsed("listing", percent(listingShare())),
                Placeholder.unparsed("sales", percent(salesFee())),
                Placeholder.unparsed("days", Integer.toString(settings.days()))));
        List<DialogInput> inputs = new ArrayList<>();
        String initial = unit > 0 ? Long.toString(Math.max(1, Math.round(unit * shown.getAmount()))) : "";
        inputs.add(DialogInput.text("price", m.get(player, "market.sell.price")).initial(initial).maxLength(15)
                .build());
        if (shown.getAmount() > 1) {
            inputs.add(DialogInput.numberRange("amount", m.get(player, "market.sell.amount"), 1, shown.getAmount())
                    .step(1f).initial((float) shown.getAmount()).labelFormat("%s: %s").build());
        }
        plugin.dialogs().form(player, m.get(player, "market.sell.title"), shown, lines, inputs,
                m.get(player, "market.sell.confirm"), m.get(player, "cancel"), response -> {
                    long price = parseMoney(response.getText("price"));
                    Float amount = response.getFloat("amount");
                    int count = amount == null ? shown.getAmount() : Math.round(amount);
                    if (price < 1) {
                        m.send(player, "market.sell.bad-price");
                        return;
                    }
                    list(player, shown, count, price);
                });
    }

    /** Takes {@code count} of the item from the player's hand and lists it. */
    void list(Player player, ItemStack expected, int count, long price) {
        Messages m = plugin.messages();
        PlayerInventory inv = player.getInventory();
        ItemStack hand = inv.getItemInMainHand();
        if (!hand.isSimilar(expected) || hand.getAmount() < count || count < 1) {
            m.send(player, "market.sell.changed");
            return;
        }
        ItemStack listed = hand.clone();
        listed.setAmount(count);
        if (hand.getAmount() == count) {
            inv.setItemInMainHand(null);
        } else {
            hand.setAmount(hand.getAmount() - count);
        }
        Settings s = settings;
        long expires = System.currentTimeMillis() + s.days() * 86_400_000L;
        UUID id = player.getUniqueId();
        plugin.accounts().async(() -> {
            MarketStore.Listed r = store.list(id, Items.encode(listed), Items.key(listed), Items.name(listed), count,
                    Money.of(price), Money.of(listingFee(price)), expires, plugin.serverName(), s.maxListings());
            if (r.status() == Status.INVALID && r.id() == MarketStore.LIMIT) {
                giveBack(id, listed);
                m.send(player, "market.sell.too-many", Placeholder.unparsed("max", Integer.toString(s.maxListings())));
                return;
            }
            if (r.status() != Status.OK) {
                giveBack(id, listed);
                m.send(player, r.status() == Status.NOT_ENOUGH ? "market.sell.no-fee" : "error");
                return;
            }
            plugin.accounts().refresh(id);
            m.send(player, "market.sell.done", Placeholder.component("item", Items.shown(listed)),
                    Placeholder.unparsed("count", Integer.toString(count)),
                    Placeholder.unparsed("price", plugin.accounts().format(Money.of(price))));
        }, () -> {
            giveBack(id, listed);
            m.send(player, "error");
        });
    }

    // --- Buying and cancelling --------------------------------------------------------------------------------

    void buy(Player player, Listing l) {
        Messages m = plugin.messages();
        Accounts a = plugin.accounts();
        ItemStack item = Items.decodeOrNull(l.item());
        if (item == null) {
            m.send(player, "market.unreadable");
            return;
        }
        List<Component> lines = List.of(
                m.get(player, "market.buy.price", Placeholder.unparsed("price", a.format(l.price()))),
                m.get(player, "market.buy.seller", Placeholder.unparsed("player", String.valueOf(l.sellerName()))));
        plugin.dialogs().confirm(player, m.get(player, "market.buy.title"), item, lines,
                m.get(player, "market.buy.confirm"), m.get(player, "cancel"), () -> a.async(() -> {
                    double share = salesFee();
                    MarketStore.Bought r = store.buy(l.id(), player.getUniqueId(), share);
                    switch (r.status()) {
                        case OK -> {
                            a.refresh(player.getUniqueId());
                            a.refresh(l.seller());
                            told(l, player.getName());
                            m.send(player, "market.buy.done", Placeholder.component("item", Items.shown(l.item(), l.name(), 0)),
                                    Placeholder.unparsed("count", Integer.toString(l.amount())));
                            Player seller = Bukkit.getPlayer(l.seller());
                            if (seller != null) {
                                long fee = Money.cut(l.price().amount(), share);
                                m.send(seller, "market.sold", Placeholder.component("item", Items.shown(l.item(), l.name(), l.amount())),
                                        Placeholder.unparsed("amount", a.format(Money.of(l.price().amount() - fee))));
                            }
                            Bukkit.getScheduler().runTask(plugin, () -> deliver(player));
                        }
                        case NOT_ENOUGH -> m.send(player, "pay.not-enough", Placeholder.unparsed("balance",
                                a.format(a.balance(player.getUniqueId()).orElse(Money.ZERO))));
                        case INVALID -> m.send(player, "market.buy.own");
                        default -> m.send(player, "market.buy.gone");
                    }
                }, () -> m.send(player, "error")));
    }

    void cancel(Player player, Listing l) {
        Messages m = plugin.messages();
        plugin.dialogs().confirm(player, m.get(player, "market.cancel.title"), Items.icon(l.item(), l.name()), List.of(),
                m.get(player, "market.cancel.confirm"), m.get(player, "cancel"), () -> plugin.accounts().async(() -> {
                    if (store.cancel(l.id(), player.getUniqueId())) {
                        m.send(player, "market.cancel.done");
                        Bukkit.getScheduler().runTask(plugin, () -> deliver(player));
                    } else {
                        m.send(player, "market.buy.gone");
                    }
                }, () -> m.send(player, "error")));
    }

    // --- From the web (worker or request threads) -----------------------------------------------------------

    /** Tells Discord about a sale, if it is big enough. */
    private void told(Listing l, String buyer) {
        Discord d = plugin.discord();
        if (d != null) {
            d.marketSale(String.valueOf(l.sellerName()), buyer, l.key(), l.name(), l.amount(), l.price());
        }
    }

    /** Buys for a player who may not be here; the item waits in their mailbox. */
    Status buyFromWeb(UUID buyer, long id) throws SQLException {
        Listing l = store.listing(id);
        if (l == null) {
            return Status.NO_ACCOUNT;
        }
        double share = salesFee();
        MarketStore.Bought r = store.buy(id, buyer, share);
        if (r.status() != Status.OK) {
            return r.status();
        }
        Accounts a = plugin.accounts();
        a.refresh(buyer);
        a.refresh(l.seller());
        told(l, a.store().account(buyer).map(Account::name).orElse("?"));
        Messages m = plugin.messages();
        Player seller = Bukkit.getPlayer(l.seller());
        if (seller != null) {
            long fee = Money.cut(l.price().amount(), share);
            m.send(seller, "market.sold", Placeholder.component("item", Items.shown(l.item(), l.name(), l.amount())),
                    Placeholder.unparsed("amount", a.format(Money.of(l.price().amount() - fee))));
        }
        Player p = Bukkit.getPlayer(buyer);
        if (p != null) {
            m.send(p, "web.market.bought", Placeholder.component("item", Items.shown(l.item(), l.name(), l.amount())));
        }
        return Status.OK;
    }

    /** Takes a player's listing down from the web; the item goes back to their mailbox. */
    boolean cancelFromWeb(UUID seller, long id) throws SQLException {
        return store.cancel(id, seller);
    }

    /**
     * Lists something waiting in the player's mailbox; the item is read on the main thread. Answers "ok", "price",
     * "limit" (too many listings), "gone" (no such mail) or "money" (can't pay the listing fee).
     */
    String listFromWeb(UUID seller, long mailId, long price) throws Exception {
        if (price < 1) {
            return "price";
        }
        Settings s = settings;
        Mail mail = store.mail(seller, 1000).stream().filter(x -> x.id() == mailId).findFirst().orElse(null);
        if (mail == null) {
            return "gone";
        }
        ItemStack item = Bukkit.getScheduler().callSyncMethod(plugin, () -> Items.decodeOrNull(mail.item()))
                .get(10, TimeUnit.SECONDS);
        if (item == null || item.getType().isAir()) {
            return "gone";
        }
        long expires = System.currentTimeMillis() + s.days() * 86_400_000L;
        MarketStore.Listed r = store.listFromMail(mailId, seller, Items.key(item), Items.name(item), item.getAmount(),
                Money.of(price), Money.of(listingFee(price)), expires, plugin.serverName(), s.maxListings());
        if (r.status() == Status.INVALID && r.id() == MarketStore.LIMIT) {
            return "limit";
        }
        if (r.status() == Status.OK) {
            plugin.accounts().refresh(seller);
            return "ok";
        }
        return r.status() == Status.NOT_ENOUGH ? "money" : "gone";
    }

    /** Closes expired listings (from any server) and tells sellers who are here. */
    void expire() throws SQLException {
        for (Listing l : store.expire(100)) {
            Player seller = Bukkit.getPlayer(l.seller());
            if (seller != null) {
                plugin.messages().send(seller, "market.expired", Placeholder.component("item", Items.shown(l.item(), l.name(), 0)));
            }
        }
    }

    // --- Mailbox ----------------------------------------------------------------------------------------------

    /** Hands over as much of the player's mail as fits in their inventory. Main thread. */
    void deliver(Player player) {
        Messages m = plugin.messages();
        UUID id = player.getUniqueId();
        plugin.accounts().async(() -> {
            List<Mail> mail = store.mail(id, 36);
            if (mail.isEmpty()) {
                return;
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                int room = emptySlots(player);
                List<Mail> take = mail.subList(0, Math.min(room, mail.size()));
                if (take.size() < mail.size()) {
                    m.send(player, "mail.full", Placeholder.unparsed("count",
                            Integer.toString(mail.size() - take.size())));
                }
                claim(player, take);
            });
        }, () -> m.send(player, "error"));
    }

    /** Claims the given mail and gives the items. Main thread. */
    void claim(Player player, List<Mail> mail) {
        if (mail.isEmpty()) {
            return;
        }
        UUID id = player.getUniqueId();
        plugin.accounts().async(() -> {
            int got = 0;
            boolean unreadable = false;
            try {
                for (Mail mm : mail) {
                    ItemStack item = Items.decodeOrNull(mm.item());
                    if (item == null) {
                        // Stays in the mailbox, for a server that can read it.
                        unreadable = true;
                    } else if (store.claim(mm.id(), id)) {
                        // One by one, so a failure later leaves none claimed and not given. If they left meanwhile,
                        // it goes back into the mailbox.
                        giveBack(id, item);
                        got++;
                    }
                }
            } finally {
                if (got > 0) {
                    plugin.messages().send(player, "mail.received", Placeholder.unparsed("count",
                            Integer.toString(got)));
                }
                if (unreadable) {
                    plugin.messages().send(player, "market.unreadable");
                }
            }
        }, () -> plugin.messages().send(player, "error"));
    }

    /** Tells a joining player about waiting mail. */
    void remind(Player player) {
        plugin.accounts().async(() -> {
            int n = store.mailCount(player.getUniqueId());
            if (n > 0) {
                plugin.messages().send(player, "mail.waiting", Placeholder.unparsed("count", Integer.toString(n)));
            }
        }, () -> { });
    }

    /** Gives an item back after a failed sale: to the player if here, else to their mailbox. Any thread. */
    void giveBack(UUID id, ItemStack item) {
        if (Bukkit.isPrimaryThread()) {
            handOver(id, item);
        } else {
            plugin.onMain(() -> handOver(id, item));
        }
    }

    private void handOver(UUID id, ItemStack item) {
        Player p = Bukkit.getPlayer(id);
        if (p != null && p.isOnline() && !p.isDead()) {
            give(p, item);
        } else {
            String encoded = Items.encode(item);
            plugin.accounts().async(() -> store.send(id, encoded, Items.name(item)),
                    // Never lose an item quietly: the log line is enough for an admin to give it back.
                    () -> plugin.getLogger().severe("Could not mail an item to " + id + "; it was: " + encoded));
        }
    }

    private static void give(Player player, ItemStack item) {
        Map<Integer, ItemStack> left = player.getInventory().addItem(item);
        for (ItemStack rest : left.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), rest);
        }
    }

    private static int emptySlots(Player player) {
        int n = 0;
        for (ItemStack i : player.getInventory().getStorageContents()) {
            if (i == null || i.getType().isAir()) {
                n++;
            }
        }
        return n;
    }

    /** "1,500", "1500" or "¥1500" as 1500; -1 when not a whole amount. */
    static long parseMoney(String text) {
        if (text == null) {
            return -1;
        }
        String digits = text.replaceAll("[,_\\s¥$円]", "");
        if (!digits.matches("\\d{1,15}")) {
            return -1;
        }
        return Long.parseLong(digits);
    }

    static String percent(double share) {
        double p = share * 100;
        return p == Math.rint(p) ? Long.toString((long) p) : String.format(Locale.ROOT, "%.1f", p);
    }
}
