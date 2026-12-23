package sh.aki.ballast.paper;

import io.papermc.paper.event.player.PlayerTradeEvent;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityTameEvent;
import org.bukkit.event.inventory.BrewEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.FurnaceExtractEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerShearEntityEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import sh.aki.ballast.core.jobs.ActionType;

/** Turns what players do into job actions. Only actions that really happened (not cancelled) count. */
final class JobListener implements Listener {

    /** Crops that pay when broken fully grown, and nothing before. */
    private static final Set<Material> CROPS = Set.of(Material.WHEAT, Material.CARROTS, Material.POTATOES,
            Material.BEETROOTS, Material.NETHER_WART, Material.COCOA, Material.TORCHFLOWER_CROP,
            Material.PITCHER_CROP);
    /** Places where a block was just broken: placing there again pays nothing for a while. */
    private static final long REPLACE_MILLIS = 5 * 60_000;

    private final JobService jobs;
    private final PlacedBlocks placed;
    private final NamespacedKey explored;
    /** On falling sand and the like that a player had placed. */
    private final NamespacedKey fell;
    private final Map<Location, UUID> brewers = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Location, UUID> eldest) {
            return size() > 4096;
        }
    };
    private final BallastPlugin plugin;
    private final Map<Location, Long> broken = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Location, Long> eldest) {
            return size() > 20_000;
        }
    };

    JobListener(BallastPlugin plugin, JobService jobs) {
        this.plugin = plugin;
        this.jobs = jobs;
        this.placed = new PlacedBlocks(plugin);
        this.explored = new NamespacedKey(plugin, "explored");
        this.fell = new NamespacedKey(plugin, "placed");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        Material type = block.getType();
        boolean wasPlaced = placed.unmark(block);
        broken.put(block.getLocation(), System.currentTimeMillis());
        if (CROPS.contains(type)) {
            if (block.getBlockData() instanceof Ageable age && age.getAge() >= age.getMaximumAge()) {
                jobs.earn(event.getPlayer(), ActionType.HARVEST, key(type), 1);
            }
            return;
        }
        if (!wasPlaced) {
            jobs.earn(event.getPlayer(), ActionType.BREAK, key(type), 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onPlace(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        if (CROPS.contains(block.getType())) {
            return;
        }
        placed.mark(block);
        Long last = broken.get(block.getLocation());
        if (last != null && System.currentTimeMillis() - last < REPLACE_MILLIS) {
            return;
        }
        jobs.earn(event.getPlayer(), ActionType.PLACE, key(block.getType()), 1);
    }

    /** Blocks gone without a player: what grows there later is not the block that was placed. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onBurn(BlockBurnEvent event) {
        placed.unmark(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onExplode(EntityExplodeEvent event) {
        event.blockList().forEach(placed::unmark);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onExplode(BlockExplodeEvent event) {
        event.blockList().forEach(placed::unmark);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onPistonOut(BlockPistonExtendEvent event) {
        placed.moved(event.getBlocks(), event.getDirection());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onPistonIn(BlockPistonRetractEvent event) {
        placed.moved(event.getBlocks(), event.getDirection());
    }

    /** Sand and gravel take the mark with them when they fall, or placing them in the air would make money. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onFall(EntityChangeBlockEvent event) {
        if (!(event.getEntity() instanceof FallingBlock falling)) {
            return;
        }
        PersistentDataContainer data = falling.getPersistentDataContainer();
        if (data.has(fell)) {
            placed.mark(event.getBlock());
        } else if (event.getBlock().getType() == falling.getBlockData().getMaterial()
                && placed.unmark(event.getBlock())) {
            data.set(fell, PersistentDataType.BYTE, (byte) 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    void onKill(EntityDeathEvent event) {
        Player killer = event.getEntity().getKiller();
        if (killer == null) {
            return;
        }
        CreatureSpawnEvent.SpawnReason why = event.getEntity().getEntitySpawnReason();
        if (why == CreatureSpawnEvent.SpawnReason.SPAWNER || why == CreatureSpawnEvent.SpawnReason.TRIAL_SPAWNER) {
            return;
        }
        jobs.earn(killer, ActionType.KILL, key(event.getEntity()), 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onFish(PlayerFishEvent event) {
        if (event.getState() == PlayerFishEvent.State.CAUGHT_FISH && event.getCaught() instanceof Item item) {
            jobs.earn(event.getPlayer(), ActionType.FISH, key(item.getItemStack().getType()), 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onCraft(CraftItemEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        ItemStack result = event.getRecipe().getResult();
        if (result.getAmount() < 1) {
            return;
        }
        int most = 1;
        if (event.isShiftClick()) {
            // Shift-click crafts at most as many as the fewest ingredients allow.
            most = Integer.MAX_VALUE;
            for (ItemStack in : event.getInventory().getMatrix()) {
                if (in != null && !in.getType().isAir()) {
                    most = Math.min(most, in.getAmount());
                }
            }
            if (most == Integer.MAX_VALUE) {
                most = 1;
            }
        }
        // The event comes before the game checks there is room for the result, so pay for what really arrived:
        // a full inventory or a different item on the cursor makes nothing.
        int before = held(player, result);
        int cap = most;
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            int made = Math.min(cap, Math.max(0, held(player, result) - before) / result.getAmount());
            if (made > 0) {
                jobs.earn(player, ActionType.CRAFT, key(result.getType()), (double) made * result.getAmount());
            }
        });
    }

    /** How many of an item a player has in their inventory and on the cursor. */
    private static int held(Player player, ItemStack item) {
        int n = 0;
        for (ItemStack i : player.getInventory().getStorageContents()) {
            if (i != null && i.isSimilar(item)) {
                n += i.getAmount();
            }
        }
        ItemStack cursor = player.getItemOnCursor();
        if (cursor.isSimilar(item)) {
            n += cursor.getAmount();
        }
        return n;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    void onSmelt(FurnaceExtractEvent event) {
        jobs.earn(event.getPlayer(), ActionType.SMELT, key(event.getItemType()), event.getItemAmount());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onOpen(InventoryOpenEvent event) {
        if (event.getInventory().getType() == InventoryType.BREWING && event.getInventory().getLocation() != null
                && event.getPlayer() instanceof Player p) {
            brewers.put(event.getInventory().getLocation().toBlockLocation(), p.getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onBrew(BrewEvent event) {
        UUID who = brewers.get(event.getBlock().getLocation().toBlockLocation());
        Player player = who == null ? null : Bukkit.getPlayer(who);
        if (player == null) {
            return;
        }
        for (ItemStack potion : event.getResults()) {
            if (potion != null && !potion.getType().isAir()) {
                jobs.earn(player, ActionType.BREW, key(potion.getType()), 1);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onEnchant(EnchantItemEvent event) {
        jobs.earn(event.getEnchanter(), ActionType.ENCHANT, "level", event.getExpLevelCost());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onBreed(EntityBreedEvent event) {
        if (event.getBreeder() instanceof Player p) {
            jobs.earn(p, ActionType.BREED, key(event.getEntity()), 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onTame(EntityTameEvent event) {
        if (event.getOwner() instanceof Player p) {
            jobs.earn(p, ActionType.TAME, key(event.getEntity()), 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onShear(PlayerShearEntityEvent event) {
        jobs.earn(event.getPlayer(), ActionType.SHEAR, key(event.getEntity()), 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onTrade(PlayerTradeEvent event) {
        jobs.earn(event.getPlayer(), ActionType.TRADE, key(event.getTrade().getResult().getType()), 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onMove(PlayerMoveEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();
        if (from.getBlockX() >> 4 == to.getBlockX() >> 4 && from.getBlockZ() >> 4 == to.getBlockZ() >> 4
                && from.getWorld() == to.getWorld()) {
            return;
        }
        PersistentDataContainer data = to.getChunk().getPersistentDataContainer();
        if (data.has(explored)) {
            return;
        }
        data.set(explored, PersistentDataType.BYTE, (byte) 1);
        jobs.earn(event.getPlayer(), ActionType.EXPLORE, "chunk", 1);
    }

    private static String key(Material type) {
        return type.getKey().getKey();
    }

    private static String key(Entity entity) {
        return entity.getType().getKey().getKey().toLowerCase(Locale.ROOT);
    }
}
