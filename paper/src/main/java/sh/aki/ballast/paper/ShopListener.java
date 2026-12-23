package sh.aki.ballast.paper;

import java.util.List;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Chest;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.InventoryHolder;

/** Opens shops to customers and keeps shop chests safe from everyone but their owner. */
final class ShopListener implements Listener {

    private static final List<BlockFace> SIDES = List.of(BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST,
            BlockFace.WEST);

    private final Shops shops;
    private final BallastPlugin plugin;

    ShopListener(BallastPlugin plugin, Shops shops) {
        this.plugin = plugin;
        this.shops = shops;
    }

    /** Customers trade instead of opening the chest. The owner opens it to stock it. */
    @EventHandler(priority = EventPriority.HIGH)
    void onClick(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND || block == null
                || !shops.isShop(block)) {
            return;
        }
        if (owns(event.getPlayer(), block) && !event.getPlayer().isSneaking()) {
            return;
        }
        event.setCancelled(true);
        if (!event.getPlayer().hasPermission("ballast.shop")) {
            plugin.messages().send(event.getPlayer(), "shop.no-permission");
            return;
        }
        shops.open(event.getPlayer(), block);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    void onBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (!shops.isShop(block)) {
            return;
        }
        Player player = event.getPlayer();
        if (!owns(player, block) && !player.hasPermission("ballast.admin")) {
            event.setCancelled(true);
            plugin.messages().send(player, "shop.not-yours");
            return;
        }
        shops.remove(block);
        plugin.messages().send(player, "shop.removed");
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    void onExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(shops::isShop);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    void onExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(shops::isShop);
    }

    /** A wither breaks blocks without an explosion. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    void onChange(EntityChangeBlockEvent event) {
        Material type = event.getBlock().getType();
        if ((type == Material.CHEST || type == Material.TRAPPED_CHEST) && shops.isShop(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    /** Hoppers and the like cannot take goods out of a shop. Putting them in is fine. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    void onHopper(InventoryMoveItemEvent event) {
        if (event.getSource().getHolder(false) instanceof Chest c && shops.isShop(c.getBlock())) {
            event.setCancelled(true);
        }
    }

    /** A chest next to a shop would join it into a double chest. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    void onPlace(BlockPlaceEvent event) {
        Material type = event.getBlockPlaced().getType();
        if (type != Material.CHEST && type != Material.TRAPPED_CHEST) {
            return;
        }
        for (BlockFace side : SIDES) {
            Block next = event.getBlockPlaced().getRelative(side);
            if (next.getType() == type && shops.isShop(next)) {
                event.setCancelled(true);
                plugin.messages().send(event.getPlayer(), "shop.no-double");
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    void onClose(InventoryCloseEvent event) {
        InventoryHolder holder = event.getInventory().getHolder(false);
        if (holder instanceof Chest c && shops.isShop(c.getBlock())) {
            shops.stocked(c.getBlock());
        }
    }

    private boolean owns(Player player, Block block) {
        return player.getUniqueId().equals(shops.owner(block));
    }
}
