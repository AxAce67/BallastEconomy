package sh.aki.ballast.paper;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import sh.aki.ballast.core.shop.Shop;

/** /shop: set up a shop on the chest you look at, close it, list your shops, or find shops for an item. */
final class ShopCommands {

    private final BallastPlugin plugin;

    ShopCommands(BallastPlugin plugin) {
        this.plugin = plugin;
    }

    void register(Commands commands) {
        commands.register(Commands.literal("shop")
                .requires(s -> s.getSender().hasPermission("ballast.shop"))
                .executes(c -> player(c, p -> plugin.shops().setUp(p, target(p))))
                .then(Commands.literal("create").then(Commands.argument("price", LongArgumentType.longArg(1))
                        .executes(c -> player(c, p -> create(p, LongArgumentType.getLong(c, "price"), -1, "sell")))
                        .then(Commands.argument("amount", IntegerArgumentType.integer(1, 64))
                                .executes(c -> player(c, p -> create(p, LongArgumentType.getLong(c, "price"),
                                        IntegerArgumentType.getInteger(c, "amount"), "sell")))
                                .then(Commands.argument("mode", StringArgumentType.word())
                                        .suggests((c, b) -> b.suggest("sell").suggest("buy").buildFuture())
                                        .executes(c -> player(c, p -> create(p, LongArgumentType.getLong(c, "price"),
                                                IntegerArgumentType.getInteger(c, "amount"),
                                                StringArgumentType.getString(c, "mode"))))))))
                .then(Commands.literal("remove").executes(c -> player(c, this::remove)))
                .then(Commands.literal("map").executes(c -> player(c, this::map)))
                .then(Commands.literal("list").executes(c -> player(c, p -> list(p, null, true))))
                .then(Commands.literal("find").executes(c -> player(c, this::find)))
                .build(), "Chest shops", List.of("shops"));
    }

    private void create(Player p, long price, int amount, String mode) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) {
            plugin.messages().send(p, "market.hold-item");
            return;
        }
        plugin.shops().create(p, target(p), hand, amount < 0 ? Math.min(hand.getAmount(), hand.getMaxStackSize())
                : amount, price, !"buy".equalsIgnoreCase(mode), false);
    }

    private void remove(Player p) {
        Block b = ownShop(p);
        if (b != null) {
            plugin.shops().remove(b);
            plugin.messages().send(p, "shop.removed");
        }
    }

    private void map(Player p) {
        if (!plugin.shopsOnMap()) {
            plugin.messages().send(p, "shop.map.disabled");
            return;
        }
        Block b = ownShop(p);
        if (b != null) {
            plugin.shops().toggleMap(p, b);
        }
    }

    /** The shop looked at, when it is the player's own or they are an admin; otherwise says why not and gives null. */
    private Block ownShop(Player p) {
        Block b = target(p);
        Shops shops = plugin.shops();
        if (b == null || !shops.isShop(b)) {
            plugin.messages().send(p, "shop.look");
            return null;
        }
        if (!p.getUniqueId().equals(shops.owner(b)) && !p.hasPermission("ballast.admin")) {
            plugin.messages().send(p, "shop.not-yours");
            return null;
        }
        return b;
    }

    private void find(Player p) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) {
            plugin.messages().send(p, "market.hold-item");
            return;
        }
        list(p, Items.key(hand), false);
    }

    /** Your shops, or the shops selling an item, as a menu; click to go there when it is on this server. */
    private void list(Player p, String key, boolean own) {
        Messages m = plugin.messages();
        Accounts a = plugin.accounts();
        a.async(() -> {
            List<Shop> found = own ? plugin.shops().store().owned(p.getUniqueId())
                    : plugin.shops().store().find(key, true, 45);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (found.isEmpty()) {
                    m.send(p, own ? "shop.none" : "shop.none-for");
                    return;
                }
                Menu menu = new Menu(6, m.get(p, own ? "shop.list.mine" : "shop.list.found"));
                for (int i = 0; i < Math.min(45, found.size()); i++) {
                    Shop s = found.get(i);
                    ItemStack icon = Items.icon(s.item(), s.name());
                    icon.setAmount(Math.min(s.amount(), icon.getMaxStackSize()));
                    boolean here = s.server().equals(plugin.serverName());
                    icon.editMeta(meta -> {
                        List<Component> lore = new ArrayList<>();
                        lore.add(MarketMenu.plain(m.get(p, s.selling() ? "shop.offer.sell" : "shop.offer.buy",
                                Placeholder.unparsed("count", Integer.toString(s.amount())),
                                Placeholder.unparsed("price", a.format(s.price())))));
                        lore.add(MarketMenu.plain(m.get(p, "shop.offer.owner",
                                Placeholder.unparsed("player", String.valueOf(s.ownerName())))));
                        lore.add(MarketMenu.plain(m.get(p, "shop.list.where",
                                Placeholder.unparsed("server", s.server()), Placeholder.unparsed("world", s.world()),
                                Placeholder.unparsed("x", Integer.toString(s.x())),
                                Placeholder.unparsed("y", Integer.toString(s.y())),
                                Placeholder.unparsed("z", Integer.toString(s.z())))));
                        if (own && plugin.shopsOnMap()) {
                            lore.add(MarketMenu.plain(m.get(p, s.onMap() ? "shop.list.map" : "shop.list.no-map")));
                        }
                        if (here && plugin.shops().settings().teleport()) {
                            lore.add(MarketMenu.plain(m.get(p, "shop.list.go")));
                        }
                        meta.lore(lore);
                    });
                    menu.set(i, icon, c -> {
                        World w = Bukkit.getWorld(s.world());
                        if (!here || w == null || !plugin.shops().settings().teleport()) {
                            return;
                        }
                        p.closeInventory();
                        Location chest = new Location(w, s.x() + 0.5, s.y(), s.z() + 0.5);
                        Location stand = chest.clone().add(0, 1, 0);
                        stand.setDirection(chest.toVector().subtract(stand.toVector()));
                        p.teleportAsync(safe(stand));
                    });
                }
                p.openInventory(menu.getInventory());
            });
        }, () -> m.send(p, "error"));
    }

    /** Above the chest: the first two free blocks going up. */
    private static Location safe(Location at) {
        Location l = at.clone();
        for (int i = 0; i < 8 && !(l.getBlock().isPassable() && l.clone().add(0, 1, 0).getBlock().isPassable()); i++) {
            l.add(0, 1, 0);
        }
        return l;
    }

    private static Block target(Player p) {
        Block b = p.getTargetBlockExact(5);
        return b != null && (b.getType() == Material.CHEST || b.getType() == Material.TRAPPED_CHEST) ? b : null;
    }

    private int player(CommandContext<CommandSourceStack> c, Consumer<Player> action) {
        if (c.getSource().getSender() instanceof Player p) {
            action.accept(p);
        } else {
            plugin.messages().send(c.getSource().getSender(), "players-only");
        }
        return Command.SINGLE_SUCCESS;
    }
}
