package sh.aki.ballast.paper;

import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.block.TileState;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.Status;
import sh.aki.ballast.core.land.Flag;
import sh.aki.ballast.core.shop.Shop;
import sh.aki.ballast.core.shop.ShopStore;

/**
 * Chest shops. The chest keeps its shop id in its own data, so finding the shop for a chest needs no database
 * read. Goods move on the main thread and money in the database; if the money fails, the goods go back.
 */
final class Shops {

    /** @param map whether owners may put their shops on the web map */
    record Settings(double salesFee, int maxShops, boolean teleport, boolean map) {
    }

    private final BallastPlugin plugin;
    private final ShopStore store;
    private final NamespacedKey idKey;
    private final NamespacedKey displayKey;
    private final NamespacedKey ownerKey;
    private volatile Settings settings;

    Shops(BallastPlugin plugin, ShopStore store, Settings settings) {
        this.plugin = plugin;
        this.store = store;
        this.settings = settings;
        this.idKey = new NamespacedKey(plugin, "shop");
        this.displayKey = new NamespacedKey(plugin, "shop_display");
        this.ownerKey = new NamespacedKey(plugin, "shop_owner");
    }

    ShopStore store() {
        return store;
    }

    Settings settings() {
        return settings;
    }

    void settings(Settings settings) {
        this.settings = settings;
    }

    /** The shop id of a chest, or -1. */
    long shopId(Block block) {
        if (!(block.getState(false) instanceof TileState t)) {
            return -1;
        }
        Long id = t.getPersistentDataContainer().get(idKey, PersistentDataType.LONG);
        return id == null ? -1 : id;
    }

    /** The owner of a shop chest, or null. */
    UUID owner(Block block) {
        if (!(block.getState(false) instanceof TileState t)) {
            return null;
        }
        String id = t.getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING);
        return id == null ? null : UUID.fromString(id);
    }

    boolean isShop(Block block) {
        return shopId(block) >= 0;
    }

    // --- Creating and removing --------------------------------------------------------------------------------

    /** Asks the owner how to set up a shop on this chest, selling or buying the item in their hand. */
    void setUp(Player player, Block chest) {
        Messages m = plugin.messages();
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (!checkChest(player, chest) || hand.getType().isAir()) {
            if (hand.getType().isAir()) {
                m.send(player, "market.hold-item");
            }
            return;
        }
        ItemStack shown = hand.clone();
        List<DialogInput> inputs = new ArrayList<>(List.of(
                DialogInput.singleOption("mode", m.get(player, "shop.create.mode"), List.of(
                        SingleOptionDialogInput.OptionEntry.create("sell", m.get(player, "shop.mode.sell"), true),
                        SingleOptionDialogInput.OptionEntry.create("buy", m.get(player, "shop.mode.buy"), false)))
                        .build(),
                DialogInput.numberRange("amount", m.get(player, "shop.create.amount"), 1,
                        shown.getMaxStackSize()).step(1f).initial((float) Math.min(shown.getAmount(),
                        shown.getMaxStackSize())).labelFormat("%s: %s").build(),
                DialogInput.text("price", m.get(player, "shop.create.price")).maxLength(15).build()));
        if (plugin.shopsOnMap()) {
            inputs.add(DialogInput.bool("map", m.get(player, "shop.create.map")).initial(false).build());
        }
        plugin.dialogs().form(player, m.get(player, "shop.create.title"), shown, List.of(
                m.get(player, "shop.create.hint")), inputs, m.get(player, "shop.create.confirm"),
                m.get(player, "cancel"), r -> {
                    long price = Market.parseMoney(r.getText("price"));
                    Float amount = r.getFloat("amount");
                    if (price < 1) {
                        m.send(player, "market.sell.bad-price");
                        return;
                    }
                    create(player, chest, shown, amount == null ? 1
                            : Math.clamp(Math.round(amount), 1, shown.getMaxStackSize()), price,
                            !"buy".equals(r.getText("mode")), Boolean.TRUE.equals(r.getBoolean("map")));
                });
    }

    void create(Player player, Block chest, ItemStack template, int amount, long price, boolean selling,
            boolean onMap) {
        Messages m = plugin.messages();
        if (!checkChest(player, chest)) {
            return;
        }
        ItemStack item = template.clone();
        item.setAmount(1);
        Location at = chest.getLocation();
        UUID owner = player.getUniqueId();
        plugin.accounts().async(() -> {
            if (store.owned(owner).size() >= settings.maxShops()) {
                m.send(player, "shop.too-many", Placeholder.unparsed("max", Integer.toString(settings.maxShops())));
                return;
            }
            long id = store.create(owner, plugin.serverName(), at.getWorld().getName(), at.getBlockX(),
                    at.getBlockY(), at.getBlockZ(), Items.encode(item), Items.key(item), Items.name(item), amount,
                    Money.of(price), selling);
            if (onMap && plugin.shopsOnMap()) {
                store.onMap(id, true);
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!(chest.getState() instanceof Chest state) || isShop(chest)) {
                    plugin.accounts().async(() -> store.delete(id), () -> { });
                    m.send(player, "shop.not-chest");
                    return;
                }
                state.getPersistentDataContainer().set(idKey, PersistentDataType.LONG, id);
                state.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING, owner.toString());
                state.update();
                plugin.accounts().async(() -> {
                    Shop shop = store.get(id);
                    Bukkit.getScheduler().runTask(plugin, () -> refreshDisplay(chest, shop));
                }, () -> { });
                if (onMap) {
                    plugin.redrawMap();
                }
                m.send(player, "shop.created", Placeholder.component("item", Items.shown(item)),
                        Placeholder.unparsed("count", Integer.toString(amount)),
                        Placeholder.unparsed("price", plugin.accounts().format(Money.of(price))));
            });
        }, () -> m.send(player, "error"));
    }

    /** Closes the shop on this chest (the chest and its contents stay). Main thread. */
    void remove(Block chest) {
        long id = shopId(chest);
        if (id < 0) {
            return;
        }
        if (chest.getState() instanceof TileState t) {
            removeDisplay(t.getPersistentDataContainer());
            t.getPersistentDataContainer().remove(idKey);
            t.getPersistentDataContainer().remove(ownerKey);
            t.update();
        }
        plugin.accounts().async(() -> {
            Shop shop = store.get(id);
            store.delete(id);
            if (shop != null && shop.onMap()) {
                plugin.onMain(plugin::redrawMap);
            }
        }, () -> { });
    }

    /** Puts the shop on this chest on the web map, or takes it off when it is there. */
    void toggleMap(Player player, Block chest) {
        Messages m = plugin.messages();
        long id = shopId(chest);
        plugin.accounts().async(() -> {
            Shop shop = store.get(id);
            if (shop == null) {
                m.send(player, "shop.gone");
                return;
            }
            store.onMap(id, !shop.onMap());
            m.send(player, shop.onMap() ? "shop.map.off" : "shop.map.on");
            plugin.onMain(plugin::redrawMap);
        }, () -> m.send(player, "error"));
    }

    private boolean checkChest(Player player, Block chest) {
        Messages m = plugin.messages();
        if (chest == null || !(chest.getState(false) instanceof Chest c)) {
            m.send(player, "shop.not-chest");
            return false;
        }
        if (c.getInventory().getSize() > 27) {
            m.send(player, "shop.double");
            return false;
        }
        if (isShop(chest)) {
            m.send(player, "shop.already");
            return false;
        }
        // Only a chest you could open and break yourself: otherwise anyone could sell what is in someone else's.
        Land land = plugin.land();
        if (land != null && !(land.can(player, chest, Flag.BUILD)
                && land.can(player, chest, Flag.CONTAINERS))) {
            m.send(player, "shop.not-your-chest");
            return false;
        }
        return true;
    }

    // --- Trading ----------------------------------------------------------------------------------------------

    /** A customer clicked a shop chest: show what it trades and ask how many times. Main thread. */
    void open(Player player, Block chest) {
        long id = shopId(chest);
        Messages m = plugin.messages();
        plugin.accounts().async(() -> {
            Shop shop = store.get(id);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (shop == null) {
                    m.send(player, "shop.gone");
                    return;
                }
                offer(player, chest, shop);
            });
        }, () -> m.send(player, "error"));
    }

    private void offer(Player player, Block chest, Shop shop) {
        Messages m = plugin.messages();
        Accounts a = plugin.accounts();
        ItemStack item = Items.decodeOrNull(shop.item());
        if (item == null || shop.amount() < 1) {
            m.send(player, "market.unreadable");
            return;
        }
        if (shopId(chest) != shop.id() || !(chest.getState(false) instanceof Chest c)) {
            m.send(player, "shop.gone");
            return;
        }
        Inventory stock = c.getInventory();
        int max = shop.selling()
                ? Math.min(count(stock, item) / shop.amount(), room(player.getInventory(), item) / shop.amount())
                : Math.min(count(player.getInventory(), item) / shop.amount(), room(stock, item) / shop.amount());
        if (max < 1) {
            m.send(player, shop.selling() ? (count(stock, item) < shop.amount() ? "shop.empty" : "shop.no-room")
                    : (count(player.getInventory(), item) < shop.amount() ? "shop.need-items" : "shop.full"),
                    Placeholder.component("item", Items.shown(item)), Placeholder.unparsed("count",
                            Integer.toString(shop.amount())));
            return;
        }
        ItemStack shown = item.clone();
        shown.setAmount(Math.min(shop.amount(), shown.getMaxStackSize()));
        List<Component> lines = new ArrayList<>();
        lines.add(m.get(player, shop.selling() ? "shop.offer.sell" : "shop.offer.buy",
                Placeholder.unparsed("count", Integer.toString(shop.amount())),
                Placeholder.unparsed("price", a.format(shop.price()))));
        lines.add(m.get(player, "shop.offer.owner", Placeholder.unparsed("player", String.valueOf(shop.ownerName()))));
        List<DialogInput> inputs = max == 1 ? List.of() : List.of(DialogInput.numberRange("times",
                m.get(player, "shop.offer.times"), 1, max).step(1f).initial(1f).labelFormat("%s: %s").build());
        plugin.dialogs().form(player, m.get(player, shop.selling() ? "shop.offer.title-sell" : "shop.offer.title-buy"),
                shown, lines, inputs, m.get(player, shop.selling() ? "shop.offer.confirm-sell"
                        : "shop.offer.confirm-buy"), m.get(player, "cancel"), r -> {
                    Float times = r.getFloat("times");
                    trade(player, chest, shop, times == null ? 1 : Math.round(times));
                });
    }

    /** To the customer, wherever they are by now: their inventory, their mailbox, or the ground without a market. */
    private void toCustomer(UUID id, List<ItemStack> items, Location where) {
        Market market = plugin.market();
        Player now = Bukkit.getPlayer(id);
        if (market != null) {
            items.forEach(item -> market.giveBack(id, item));
        } else if (now != null && !now.isDead()) {
            put(now.getInventory(), items, now.getLocation());
        } else {
            items.forEach(item -> where.getWorld().dropItemNaturally(where, item));
        }
    }

    /** Into the shop's chest as it is now, or to the ground there when it is gone. */
    private void toChest(Block chest, List<ItemStack> items) {
        Location where = chest.getLocation();
        if (chest.getState(false) instanceof Chest c) {
            put(c.getInventory(), items, where);
        } else {
            items.forEach(item -> where.getWorld().dropItemNaturally(where, item));
        }
    }

    private void trade(Player player, Block chest, Shop shop, int times) {
        Messages m = plugin.messages();
        Accounts a = plugin.accounts();
        if (shopId(chest) != shop.id() || times < 1) {
            m.send(player, "shop.gone");
            return;
        }
        ItemStack item = Items.decodeOrNull(shop.item());
        if (item == null || !(chest.getState(false) instanceof Chest c)) {
            m.send(player, "shop.gone");
            return;
        }
        int total = shop.amount() * times;
        Inventory stock = c.getInventory();
        Inventory from = shop.selling() ? stock : player.getInventory();
        Inventory to = shop.selling() ? player.getInventory() : stock;
        if (count(from, item) < total || room(to, item) < total) {
            m.send(player, "shop.changed");
            return;
        }
        List<ItemStack> moved = take(from, item, total);
        UUID id = player.getUniqueId();
        Location where = player.getLocation();
        Runnable undo = () -> {
            if (shop.selling()) {
                toChest(chest, moved);
            } else {
                toCustomer(id, moved, where);
            }
        };
        a.async(() -> {
            Status s = store.pay(shop, id, times, plugin.fee(settings.salesFee()));
            plugin.onMain(() -> {
                if (s != Status.OK) {
                    undo.run();
                    m.send(player, switch (s) {
                        case NOT_ENOUGH -> shop.selling() ? "shop.no-money" : "shop.owner-no-money";
                        default -> "error";
                    });
                    return;
                }
                if (shop.selling()) {
                    // Paid, then left before the goods were handed over: they wait in the mailbox.
                    toCustomer(id, moved, where);
                } else {
                    toChest(chest, moved);
                }
                a.async(() -> {
                    a.refresh(id);
                    a.refresh(shop.owner());
                }, () -> { });
                Component what = Items.shown(shop.item(), shop.name(), total);
                Money price = Money.of(shop.price().amount() * times);
                m.send(player, shop.selling() ? "shop.bought" : "shop.sold-to", Placeholder.component("item", what),
                        Placeholder.unparsed("price", a.format(price)));
                Player owner = Bukkit.getPlayer(shop.owner());
                if (owner != null && !owner.equals(player)) {
                    m.send(owner, shop.selling() ? "shop.owner-sold" : "shop.owner-bought",
                            Placeholder.component("item", what), Placeholder.unparsed("price", a.format(price)),
                            Placeholder.unparsed("player", player.getName()));
                    if (shop.selling() && chest.getState(false) instanceof Chest left
                            && count(left.getInventory(), item) < shop.amount()) {
                        m.send(owner, "shop.owner-empty", Placeholder.component("item", Items.shown(item)));
                    }
                }
                refreshDisplay(chest, shop);
            });
        }, () -> plugin.onMain(() -> {
            undo.run();
            m.send(player, "error");
        }));
    }

    // --- The sign above the chest -----------------------------------------------------------------------------

    void refreshDisplay(Block chest, Shop shop) {
        if (shop == null || !(chest.getState() instanceof Chest state)) {
            return;
        }
        PersistentDataContainer data = state.getPersistentDataContainer();
        Messages m = plugin.messages();
        String lang = m.language(Bukkit.getConsoleSender());
        ItemStack item = Items.icon(shop.item(), shop.name());
        int stock = shop.amount() < 1 ? 0 : shop.selling() ? count(state.getInventory(), item) / shop.amount()
                : room(state.getInventory(), item) / shop.amount();
        Component name = item.getItemMeta() != null && item.getItemMeta().hasDisplayName()
                ? item.getItemMeta().displayName() : Component.translatable(item.getType());
        Component text = Component.text()
                .append(Component.text(m.raw(lang, shop.selling() ? "shop.sign.sell" : "shop.sign.buy"),
                        shop.selling() ? NamedTextColor.GREEN : NamedTextColor.AQUA))
                .appendNewline()
                .append(name.colorIfAbsent(NamedTextColor.WHITE)).append(Component.text(" ×" + shop.amount(),
                        NamedTextColor.WHITE))
                .appendNewline()
                .append(Component.text(plugin.accounts().format(shop.price()), NamedTextColor.YELLOW))
                .appendNewline()
                .append(Component.text(m.raw(lang, stock > 0 ? "shop.sign.left" : "shop.sign.none")
                        .replace("<count>", Integer.toString(stock)), NamedTextColor.GRAY))
                .build();
        TextDisplay display = display(data);
        if (display == null) {
            Location at = chest.getLocation().add(0.5, 1.45, 0.5);
            display = at.getWorld().spawn(at, TextDisplay.class, d -> {
                d.setBillboard(Display.Billboard.CENTER);
                d.setPersistent(true);
                d.setShadowed(true);
                d.setSeeThrough(false);
            });
            data.set(displayKey, PersistentDataType.STRING, display.getUniqueId().toString());
            state.update();
        }
        display.text(text);
    }

    private TextDisplay display(PersistentDataContainer data) {
        String id = data.get(displayKey, PersistentDataType.STRING);
        if (id == null) {
            return null;
        }
        Entity e = Bukkit.getEntity(UUID.fromString(id));
        return e instanceof TextDisplay t ? t : null;
    }

    private void removeDisplay(PersistentDataContainer data) {
        TextDisplay d = display(data);
        if (d != null) {
            d.remove();
        }
        data.remove(displayKey);
    }

    /** The owner closed their shop chest: show the new stock. */
    void stocked(Block chest) {
        long id = shopId(chest);
        if (id < 0) {
            return;
        }
        plugin.accounts().async(() -> {
            Shop shop = store.get(id);
            Bukkit.getScheduler().runTask(plugin, () -> refreshDisplay(chest, shop));
        }, () -> { });
    }

    // --- Inventory helpers ------------------------------------------------------------------------------------

    static int count(Inventory inv, ItemStack item) {
        int n = 0;
        for (ItemStack i : inv.getStorageContents()) {
            if (i != null && i.isSimilar(item)) {
                n += i.getAmount();
            }
        }
        return n;
    }

    /** How many of the item fit. */
    static int room(Inventory inv, ItemStack item) {
        int n = 0;
        int max = item.getMaxStackSize();
        for (ItemStack i : inv.getStorageContents()) {
            if (i == null || i.getType().isAir()) {
                n += max;
            } else if (i.isSimilar(item)) {
                n += Math.max(0, max - i.getAmount());
            }
        }
        return n;
    }

    private static List<ItemStack> take(Inventory inv, ItemStack item, int total) {
        List<ItemStack> out = new ArrayList<>();
        int left = total;
        while (left > 0) {
            ItemStack part = item.clone();
            part.setAmount(Math.min(left, item.getMaxStackSize()));
            inv.removeItem(part.clone());
            out.add(part);
            left -= part.getAmount();
        }
        return out;
    }

    private static void put(Inventory inv, List<ItemStack> items, Location spill) {
        for (ItemStack i : items) {
            Map<Integer, ItemStack> left = inv.addItem(i.clone());
            for (ItemStack rest : left.values()) {
                spill.getWorld().dropItemNaturally(spill, rest);
            }
        }
    }
}
