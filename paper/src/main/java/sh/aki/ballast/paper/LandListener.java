package sh.aki.ballast.paper;

import io.papermc.paper.event.player.PlayerOpenSignEvent;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.type.Switch;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Sheep;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.ThrownPotion;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventException;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFertilizeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.entity.AreaEffectCloudApplyEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketEntityEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerShearEntityEvent;
import org.bukkit.event.player.PlayerTakeLecternBookEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.projectiles.BlockProjectileSource;
import org.bukkit.projectiles.ProjectileSource;
import sh.aki.ballast.core.land.Claim;
import sh.aki.ballast.core.land.Flag;
import sh.aki.ballast.core.land.Option;

/**
 * Keeps land safe. Players need the right flag for what they do; nothing from outside a piece of land (liquids,
 * pistons, dispensers, growing trees, fire, explosions, projectiles) may reach into it.
 */
final class LandListener implements Listener {

    private final BallastPlugin plugin;
    private final Land land;
    private final Map<UUID, Long> lastWarning = new HashMap<>();
    private final Map<UUID, Long> lastClaim = new HashMap<>();

    LandListener(BallastPlugin plugin, Land land) {
        this.plugin = plugin;
        this.land = land;
    }

    // --- Helpers ---------------------------------------------------------------------------------------------

    /** Cancels and tells the player (not more than once a second) when they may not do this here. */
    private boolean deny(Cancellable e, Player p, Block at, Flag flag) {
        if (land.can(p, at, flag)) {
            return false;
        }
        e.setCancelled(true);
        warn(p, land.at(at), flag);
        return true;
    }

    private boolean deny(Cancellable e, Player p, Entity at, Flag flag) {
        return deny(e, p, at.getLocation().getBlock(), flag);
    }

    private void warn(Player p, Claim c, Flag flag) {
        long now = System.currentTimeMillis();
        Long last = lastWarning.get(p.getUniqueId());
        if (last != null && now - last < 1000 || c == null) {
            return;
        }
        lastWarning.put(p.getUniqueId(), now);
        Messages m = plugin.messages();
        p.sendActionBar(m.get(p, "land.denied." + flag.name().toLowerCase(Locale.ROOT),
                Placeholder.unparsed("land", land.title(p, c))));
    }

    /** The player behind a hit: the attacker itself or whoever shot the projectile. */
    private static Player player(Entity e) {
        if (e instanceof Player p) {
            return p;
        }
        if (e instanceof Projectile pr && pr.getShooter() instanceof Player p) {
            return p;
        }
        if (e instanceof AreaEffectCloud cloud && cloud.getSource() instanceof Player p) {
            return p;
        }
        if (e instanceof TNTPrimed tnt && tnt.getSource() instanceof Player p) {
            return p;
        }
        return null;
    }

    private Claim at(Block b) {
        return land.at(b);
    }

    /** True when something at {@code from} may change {@code to}: wilderness, or the same land. */
    private boolean reaches(Block from, Block to) {
        Claim target = at(to);
        return target == null || target.equals(at(from)) || same(target, at(from));
    }

    private static boolean same(Claim a, Claim b) {
        return a != null && b != null && a.id() == b.id();
    }

    /** Creatures that land protects: animals, villagers, golems and the like. Not monsters. */
    private static boolean creature(Entity e) {
        return e instanceof Mob && !(e instanceof Enemy);
    }

    // --- Blocks ----------------------------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onBreak(BlockBreakEvent e) {
        deny(e, e.getPlayer(), e.getBlock(), Flag.BUILD);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onPlace(BlockPlaceEvent e) {
        deny(e, e.getPlayer(), e.getBlockPlaced(), Flag.BUILD);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onBucket(PlayerBucketEmptyEvent e) {
        deny(e, e.getPlayer(), e.getBlock(), Flag.BUILD);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onBucket(PlayerBucketFillEvent e) {
        deny(e, e.getPlayer(), e.getBlockClicked(), Flag.BUILD);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onBucketEntity(PlayerBucketEntityEvent e) {
        deny(e, e.getPlayer(), e.getEntity(), Flag.ANIMALS);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onSign(PlayerOpenSignEvent e) {
        if (e.getCause() == PlayerOpenSignEvent.Cause.INTERACT) {
            deny(e, e.getPlayer(), e.getSign().getBlock(), Flag.BUILD);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onSign(SignChangeEvent e) {
        deny(e, e.getPlayer(), e.getBlock(), Flag.BUILD);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onLectern(PlayerTakeLecternBookEvent e) {
        deny(e, e.getPlayer(), e.getLectern().getBlock(), Flag.CONTAINERS);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onFertilize(BlockFertilizeEvent e) {
        if (e.getPlayer() != null) {
            deny(e, e.getPlayer(), e.getBlock(), Flag.BUILD);
        }
        e.getBlocks().removeIf(s -> !reaches(e.getBlock(), s.getBlock()));
    }

    /** The land tool picks corners instead of doing what it normally does. */
    @EventHandler(priority = EventPriority.LOWEST)
    void onTool(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || e.getClickedBlock() == null || e.getItem() == null
                || e.getItem().getType() != land.settings().tool()
                || !e.getPlayer().hasPermission("ballast.land")) {
            return;
        }
        if (e.getAction() == Action.LEFT_CLICK_BLOCK || e.getAction() == Action.RIGHT_CLICK_BLOCK) {
            e.setCancelled(true);
            land.pick(e.getPlayer(), e.getClickedBlock(), e.getAction() == Action.LEFT_CLICK_BLOCK);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    void onInteract(PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (b == null || e.useInteractedBlock() == Event.Result.DENY && e.useItemInHand()
                == Event.Result.DENY) {
            return;
        }
        Player p = e.getPlayer();
        if (e.getAction() == Action.PHYSICAL) {
            Flag f = b.getType() == Material.FARMLAND || b.getType() == Material.TURTLE_EGG ? Flag.BUILD : Flag.REDSTONE;
            if (!land.can(p, b, f)) {
                e.setCancelled(true);
            }
            return;
        }
        if (e.getAction() == Action.LEFT_CLICK_BLOCK) {
            // Putting out fire and hitting dragon eggs change blocks.
            Block above = b.getRelative(e.getBlockFace());
            if (above.getType() == Material.FIRE || b.getType() == Material.DRAGON_EGG) {
                deny(e, p, above, Flag.BUILD);
            }
            return;
        }
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Flag needed = blockFlag(b, e.getItem(), p.isSneaking());
        if (needed != null && !land.can(p, b, needed)) {
            e.setUseInteractedBlock(Event.Result.DENY);
            e.setUseItemInHand(Event.Result.DENY);
            warn(p, at(b), needed);
            return;
        }
        Flag item = itemFlag(e.getItem());
        if (item != null) {
            Block target = b.getRelative(e.getBlockFace());
            if (!land.can(p, b, item) || !land.can(p, target, item)) {
                e.setUseItemInHand(Event.Result.DENY);
                e.setUseInteractedBlock(Event.Result.DENY);
                warn(p, at(land.can(p, b, item) ? target : b), item);
            }
        }
    }

    /** The flag needed to use this block with a right click, or null when using it changes nothing. */
    private static Flag blockFlag(Block b, ItemStack hand, boolean sneaking) {
        Material t = b.getType();
        if (sneaking && hand != null && !hand.getType().isAir()) {
            return null; // Sneaking with an item places it instead: BlockPlaceEvent decides.
        }
        BlockState state = b.getState(false);
        // Shelves (1.21.9) hold items without being containers.
        if (state instanceof InventoryHolder || t == Material.JUKEBOX || t == Material.LECTERN
                || t == Material.CHISELED_BOOKSHELF || t == Material.DECORATED_POT) {
            return Flag.CONTAINERS;
        }
        if (Tag.DOORS.isTagged(t) || Tag.TRAPDOORS.isTagged(t) || Tag.FENCE_GATES.isTagged(t)) {
            return Flag.DOORS;
        }
        if (b.getBlockData() instanceof Switch || t == Material.REPEATER || t == Material.COMPARATOR
                || t == Material.DAYLIGHT_DETECTOR) {
            return Flag.REDSTONE;
        }
        if (Tag.ALL_SIGNS.isTagged(t)) {
            return hand != null && (hand.getType().name().endsWith("_DYE") || hand.getType() == Material.INK_SAC
                    || hand.getType() == Material.GLOW_INK_SAC || hand.getType() == Material.HONEYCOMB)
                    ? Flag.BUILD : null;
        }
        if (Tag.BEDS.isTagged(t) || Tag.ANVIL.isTagged(t) || Tag.CAULDRONS.isTagged(t) || Tag.FLOWER_POTS.isTagged(t)
                || Tag.CANDLES.isTagged(t) || Tag.CANDLE_CAKES.isTagged(t) || Tag.CAMPFIRES.isTagged(t)
                || t == Material.NOTE_BLOCK || t == Material.CAKE || t == Material.COMPOSTER
                || t == Material.RESPAWN_ANCHOR || t == Material.BEACON || t == Material.BELL
                || t == Material.ITEM_FRAME || t == Material.VAULT || t == Material.TRIAL_SPAWNER) {
            return Flag.USE;
        }
        if (t == Material.SWEET_BERRY_BUSH || t == Material.CAVE_VINES || t == Material.CAVE_VINES_PLANT
                || t == Material.BEEHIVE || t == Material.BEE_NEST || t == Material.PUMPKIN
                || t == Material.DRAGON_EGG || t == Material.REDSTONE_WIRE || t == Material.SPAWNER
                || t.name().endsWith("COPPER_GOLEM_STATUE")) {
            return Flag.BUILD;
        }
        return null;
    }

    /** The flag needed to use this item on a block, or null when it changes nothing. */
    private static Flag itemFlag(ItemStack item) {
        if (item == null) {
            return null;
        }
        Material t = item.getType();
        String n = t.name();
        if (Tag.ITEMS_BOATS.isTagged(t) || Tag.ITEMS_CHEST_BOATS.isTagged(t) || n.endsWith("MINECART")) {
            return Flag.VEHICLES;
        }
        if (n.endsWith("_AXE") || n.endsWith("_SHOVEL") || n.endsWith("_HOE") || n.endsWith("_SPAWN_EGG")
                || t == Material.BONE_MEAL || t == Material.HONEYCOMB || t == Material.BRUSH
                || t == Material.FLINT_AND_STEEL || t == Material.FIRE_CHARGE || t == Material.END_CRYSTAL
                || t == Material.ARMOR_STAND || t == Material.ITEM_FRAME || t == Material.GLOW_ITEM_FRAME
                || t == Material.PAINTING || t == Material.SHEARS || t == Material.GLASS_BOTTLE) {
            return Flag.BUILD;
        }
        return null;
    }

    // --- Entities --------------------------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onHit(EntityDamageByEntityEvent e) {
        Entity victim = e.getEntity();
        Player attacker = player(e.getDamager());
        if (attacker == null) {
            // Explosions from mobs or blocks: they don't hurt protected things on land that has explosions off.
            if ((e.getCause() == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION
                    || e.getCause() == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION) && !(victim instanceof Player)
                    && !(victim instanceof Enemy)) {
                Claim c = land.at(victim.getLocation());
                if (c != null && !c.has(Option.EXPLOSIONS)) {
                    e.setCancelled(true);
                }
            }
            return;
        }
        if (victim instanceof Player target) {
            if (target.equals(attacker)) {
                return;
            }
            Claim here = land.at(target.getLocation());
            Claim there = land.at(attacker.getLocation());
            if (here != null && !here.has(Option.PVP) || there != null && !there.has(Option.PVP)) {
                e.setCancelled(true);
                warnPvp(attacker, here != null && !here.has(Option.PVP) ? here : there);
            }
            return;
        }
        if (creature(victim)) {
            deny(e, attacker, victim, Flag.ANIMALS);
        } else if (victim instanceof Hanging || victim instanceof ArmorStand) {
            deny(e, attacker, victim, Flag.BUILD);
        } else if (victim instanceof Vehicle) {
            deny(e, attacker, victim, Flag.VEHICLES);
        }
    }

    private void warnPvp(Player p, Claim c) {
        long now = System.currentTimeMillis();
        Long last = lastWarning.get(p.getUniqueId());
        if (last == null || now - last >= 1000) {
            lastWarning.put(p.getUniqueId(), now);
            p.sendActionBar(plugin.messages().get(p, "land.denied.pvp", Placeholder.unparsed("land",
                    land.title(p, c))));
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onDamage(EntityDamageEvent e) {
        // Blocks blown up near protected things: those are covered by onHit only for entity explosions.
        if (e instanceof EntityDamageByEntityEvent || e.getCause() != EntityDamageEvent.DamageCause.BLOCK_EXPLOSION
                || e.getEntity() instanceof Player || e.getEntity() instanceof Enemy) {
            return;
        }
        Claim c = land.at(e.getEntity().getLocation());
        if (c != null && !c.has(Option.EXPLOSIONS)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onUseEntity(PlayerInteractEntityEvent e) {
        Entity t = e.getRightClicked();
        Player p = e.getPlayer();
        if (t instanceof ItemFrame) {
            deny(e, p, t, Flag.BUILD);
        } else if (t instanceof InventoryHolder && t instanceof Vehicle) {
            deny(e, p, t, Flag.CONTAINERS);
        } else if (t instanceof AbstractVillager) {
            // Trading changes nothing on the land.
            if (e.getHand() == EquipmentSlot.HAND && p.getInventory().getItemInMainHand().getType()
                    == Material.NAME_TAG) {
                deny(e, p, t, Flag.ANIMALS);
            }
        } else if (creature(t)) {
            deny(e, p, t, Flag.ANIMALS);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onArmorStand(PlayerArmorStandManipulateEvent e) {
        deny(e, e.getPlayer(), e.getRightClicked(), Flag.BUILD);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onLeash(PlayerLeashEntityEvent e) {
        deny(e, e.getPlayer(), e.getEntity(), Flag.ANIMALS);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onShear(PlayerShearEntityEvent e) {
        deny(e, e.getPlayer(), e.getEntity(), Flag.ANIMALS);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onFish(PlayerFishEvent e) {
        if (e.getState() == PlayerFishEvent.State.CAUGHT_ENTITY && e.getCaught() != null
                && !(e.getCaught() instanceof Item)) {
            Entity caught = e.getCaught();
            Flag f = caught instanceof Player ? null : creature(caught) ? Flag.ANIMALS
                    : caught instanceof Vehicle ? Flag.VEHICLES : Flag.BUILD;
            if (caught instanceof Player target && !target.equals(e.getPlayer())) {
                Claim c = land.at(target.getLocation());
                if (c != null && !c.has(Option.PVP)) {
                    e.setCancelled(true);
                }
            } else if (f != null) {
                deny(e, e.getPlayer(), caught, f);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onHangingPlace(HangingPlaceEvent e) {
        if (e.getPlayer() != null) {
            deny(e, e.getPlayer(), e.getBlock().getRelative(e.getBlockFace()), Flag.BUILD);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onHangingBreak(HangingBreakByEntityEvent e) {
        Player p = player(e.getRemover());
        if (p != null) {
            deny(e, p, e.getEntity(), Flag.BUILD);
        } else if (e.getRemover() != null && !(e.getRemover() instanceof Player)) {
            Claim c = land.at(e.getEntity().getLocation());
            if (c != null && !c.has(Option.MOB_GRIEF)) {
                e.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onHangingBreak(HangingBreakEvent e) {
        if (e.getCause() == HangingBreakEvent.RemoveCause.EXPLOSION) {
            Claim c = land.at(e.getEntity().getLocation());
            if (c != null && !c.has(Option.EXPLOSIONS)) {
                e.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onEntityPlace(EntityPlaceEvent e) {
        if (e.getPlayer() != null) {
            deny(e, e.getPlayer(), e.getBlock().getRelative(BlockFace.UP),
                    e.getEntity() instanceof Vehicle ? Flag.VEHICLES : Flag.BUILD);
        }
    }

    // --- Vehicles --------------------------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onVehicle(VehicleDamageEvent e) {
        Player p = player(e.getAttacker());
        if (p != null) {
            deny(e, p, e.getVehicle(), Flag.VEHICLES);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onVehicle(VehicleDestroyEvent e) {
        Player p = player(e.getAttacker());
        if (p != null) {
            deny(e, p, e.getVehicle(), Flag.VEHICLES);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onVehicle(VehicleEnterEvent e) {
        if (e.getEntered() instanceof Player p) {
            deny(e, p, e.getVehicle(), Flag.VEHICLES);
        }
    }

    /** Getting on anything rideable: carts and boats, and horses, pigs, striders and the like. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onMount(EntityMountEvent e) {
        if (e.getEntity() instanceof Player p && !(e.getMount() instanceof Player)) {
            deny(e, p, e.getMount(), Flag.VEHICLES);
        }
    }

    /** Riding in does not get past the ENTER flag. */
    @EventHandler(priority = EventPriority.MONITOR)
    void onVehicle(VehicleMoveEvent e) {
        if (e.getFrom().getBlockX() == e.getTo().getBlockX() && e.getFrom().getBlockZ() == e.getTo().getBlockZ()) {
            return;
        }
        Claim c = land.at(e.getTo());
        if (c == null) {
            return;
        }
        for (Entity passenger : e.getVehicle().getPassengers()) {
            if (passenger instanceof Player p && !land.can(p, e.getTo(), Flag.ENTER)) {
                e.getVehicle().removePassenger(p);
                land.putOutside(p, c);
                warn(p, c, Flag.ENTER);
            }
        }
    }

    // --- Walking in ------------------------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onMove(PlayerMoveEvent e) {
        if (e.getFrom().getBlockX() == e.getTo().getBlockX() && e.getFrom().getBlockZ() == e.getTo().getBlockZ()
                && e.getFrom().getWorld() == e.getTo().getWorld()) {
            return;
        }
        Player p = e.getPlayer();
        Claim c = land.at(e.getTo());
        if (c != null && !land.can(p, e.getTo(), Flag.ENTER)) {
            Claim from = land.at(e.getFrom());
            if (same(from, c)) {
                land.putOutside(p, c);
            } else {
                e.setCancelled(true);
            }
            warn(p, c, Flag.ENTER);
            return;
        }
        Long was = lastClaim.get(p.getUniqueId());
        long now = c == null ? -1 : c.id();
        if (was == null || was != now) {
            lastClaim.put(p.getUniqueId(), now);
            if (was != null) {
                p.sendActionBar(c == null ? plugin.messages().get(p, "land.leaving")
                        : plugin.messages().get(p, "land.entering", Placeholder.unparsed("land", land.title(p, c))));
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onTeleport(PlayerTeleportEvent e) {
        PlayerTeleportEvent.TeleportCause cause = e.getCause();
        if (cause != PlayerTeleportEvent.TeleportCause.ENDER_PEARL
                && cause != PlayerTeleportEvent.TeleportCause.CONSUMABLE_EFFECT) {
            return;
        }
        Claim c = land.at(e.getTo());
        if (c != null && !land.can(e.getPlayer(), e.getTo(), Flag.ENTER)) {
            e.setCancelled(true);
            warn(e.getPlayer(), c, Flag.ENTER);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Claim c = land.at(p.getLocation());
        if (c != null && !land.can(p, p.getLocation(), Flag.ENTER)) {
            land.putOutside(p, c);
        }
        land.remind(p);
    }

    @EventHandler
    void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        lastWarning.remove(id);
        lastClaim.remove(id);
        land.forget(e.getPlayer());
    }

    // --- The world reaching in -------------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onExplode(EntityExplodeEvent e) {
        e.blockList().removeIf(b -> {
            Claim c = at(b);
            return c != null && !c.has(Option.EXPLOSIONS);
        });
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onExplode(BlockExplodeEvent e) {
        e.blockList().removeIf(b -> {
            Claim c = at(b);
            return c != null && !c.has(Option.EXPLOSIONS);
        });
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onBurn(BlockBurnEvent e) {
        Claim c = at(e.getBlock());
        if (c != null && !c.has(Option.FIRE)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onIgnite(BlockIgniteEvent e) {
        Player p = e.getPlayer() != null ? e.getPlayer() : e.getIgnitingEntity() == null ? null
                : player(e.getIgnitingEntity());
        if (p != null) {
            deny(e, p, e.getBlock(), Flag.BUILD);
            return;
        }
        Claim c = at(e.getBlock());
        if (c == null) {
            return;
        }
        switch (e.getCause()) {
            case SPREAD, LAVA, LIGHTNING -> {
                if (!c.has(Option.FIRE)) {
                    e.setCancelled(true);
                }
            }
            default -> {
                Block source = e.getIgnitingBlock();
                if (source != null && !reaches(source, e.getBlock())) {
                    e.setCancelled(true);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onSpread(BlockSpreadEvent e) {
        if (e.getSource().getType() == Material.FIRE || e.getNewState().getType() == Material.FIRE) {
            Claim c = at(e.getBlock());
            if (c != null && !c.has(Option.FIRE)) {
                e.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onFlow(BlockFromToEvent e) {
        if (!reaches(e.getBlock(), e.getToBlock())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onPiston(BlockPistonExtendEvent e) {
        if (!pistonMayMove(e.getBlock(), e.getBlocks(), e.getDirection())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onPiston(BlockPistonRetractEvent e) {
        if (!pistonMayMove(e.getBlock(), e.getBlocks(), e.getDirection())) {
            e.setCancelled(true);
        }
    }

    /** A piston may move blocks only within its own land (or wilderness to wilderness). */
    private boolean pistonMayMove(Block piston, List<Block> moved, BlockFace direction) {
        if (!reaches(piston, piston.getRelative(direction))) {
            return false;
        }
        for (Block b : moved) {
            if (!reaches(piston, b) || !reaches(piston, b.getRelative(direction))) {
                return false;
            }
        }
        return true;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onDispense(BlockDispenseEvent e) {
        if (e.getBlock().getBlockData() instanceof Directional d && !reaches(e.getBlock(),
                e.getBlock().getRelative(d.getFacing()))) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onGrow(StructureGrowEvent e) {
        Block origin = e.getLocation().getBlock();
        if (e.getPlayer() != null && !land.can(e.getPlayer(), origin, Flag.BUILD)) {
            e.setCancelled(true);
            return;
        }
        e.getBlocks().removeIf(s -> !reaches(origin, s.getBlock()));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onChange(EntityChangeBlockEvent e) {
        Entity who = e.getEntity();
        Player p = player(who);
        if (p != null) {
            deny(e, p, e.getBlock(), Flag.BUILD);
            return;
        }
        if (who instanceof FallingBlock falling) {
            // Sand and gravel may land only where they started from (or in wilderness).
            Block from = falling.getOrigin() == null ? null : falling.getOrigin().getBlock();
            if (from != null && !reaches(from, e.getBlock())) {
                e.setCancelled(true);
                falling.remove();
            }
            return;
        }
        if (who instanceof Projectile pr) {
            ProjectileSource src = pr.getShooter();
            Block from = src instanceof BlockProjectileSource b ? b.getBlock()
                    : src instanceof LivingEntity l ? l.getLocation().getBlock() : null;
            if (from == null || !reaches(from, e.getBlock())) {
                e.setCancelled(true);
            }
            return;
        }
        if (who instanceof Sheep && e.getBlock().getType() == Material.GRASS_BLOCK) {
            // Sheep eating grass is how their wool grows back, not grief.
            return;
        }
        Claim c = at(e.getBlock());
        if (c != null && !c.has(Option.MOB_GRIEF) && !(who instanceof Player)) {
            e.setCancelled(true);
        }
    }

    /**
     * Copper golems (1.21.9) carry items between chests: only within the land they stand on, or off any land. The
     * event is newer than the oldest server this runs on, so it is looked up by name.
     */
    void guardGolems() {
        Class<? extends EntityEvent> type;
        Method block;
        Method allow;
        try {
            type = Class.forName("io.papermc.paper.event.entity.ItemTransportingEntityValidateTargetEvent")
                    .asSubclass(EntityEvent.class);
            block = type.getMethod("getBlock");
            allow = type.getMethod("setAllowed", boolean.class);
        } catch (ReflectiveOperationException e) {
            return;
        }
        plugin.getServer().getPluginManager().registerEvent(type, this, EventPriority.HIGH, (l, e) -> {
            if (!type.isInstance(e)) {
                return;
            }
            try {
                Claim stands = land.at(type.cast(e).getEntity().getLocation());
                Claim chest = at((Block) block.invoke(e));
                if (stands != chest && !same(stands, chest)) {
                    allow.invoke(e, false);
                }
            } catch (ReflectiveOperationException x) {
                throw new EventException(x);
            }
        }, plugin);
    }

    /** Splash potions from players: no effect on players where PvP is off, nor on creatures they may not touch. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onPotion(PotionSplashEvent e) {
        ThrownPotion potion = e.getPotion();
        Player thrower = player(potion);
        if (thrower == null) {
            return;
        }
        for (LivingEntity hit : e.getAffectedEntities()) {
            if (blockedFrom(thrower, hit)) {
                e.setIntensity(hit, 0);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onCloud(AreaEffectCloudApplyEvent e) {
        Player thrower = player(e.getEntity());
        if (thrower != null) {
            e.getAffectedEntities().removeIf(hit -> blockedFrom(thrower, hit));
        }
    }

    private boolean blockedFrom(Player thrower, LivingEntity hit) {
        if (hit.equals(thrower)) {
            return false;
        }
        if (hit instanceof Player) {
            Claim c = land.at(hit.getLocation());
            return c != null && !c.has(Option.PVP);
        }
        return creature(hit) && !land.can(thrower, hit.getLocation(), Flag.ANIMALS);
    }
}
