package sh.aki.ballast.paper;

import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.type.Switch;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import sh.aki.ballast.core.land.Flag;

/** Classifies right clicks before the listener checks claim permissions. */
final class InteractionFlags {
    private InteractionFlags() {}

    /** The flag needed to use this block with a right click, or null when using it changes nothing. */
    static Flag blockFlag(Block b, ItemStack hand, boolean sneaking) {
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
    static Flag itemFlag(ItemStack item) {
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
}
