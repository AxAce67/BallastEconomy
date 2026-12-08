package sh.aki.ballast.paper;

import java.util.Arrays;
import java.util.List;
import org.bukkit.Chunk;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/**
 * Remembers which blocks players placed, in each chunk's own data (saved with the world), so breaking them pays
 * nothing: placing ore and mining it again cannot make money. Kept as a sorted array of packed positions.
 */
final class PlacedBlocks {

    private final NamespacedKey key;

    PlacedBlocks(Plugin plugin) {
        this.key = new NamespacedKey(plugin, "placed");
    }

    void mark(Block block) {
        PersistentDataContainer data = block.getChunk().getPersistentDataContainer();
        int[] placed = data.getOrDefault(key, PersistentDataType.INTEGER_ARRAY, new int[0]);
        int p = pack(block);
        int i = Arrays.binarySearch(placed, p);
        if (i >= 0) {
            return;
        }
        int at = -i - 1;
        int[] more = new int[placed.length + 1];
        System.arraycopy(placed, 0, more, 0, at);
        more[at] = p;
        System.arraycopy(placed, at, more, at + 1, placed.length - at);
        data.set(key, PersistentDataType.INTEGER_ARRAY, more);
    }

    /** Forgets the block and says whether a player had placed it. */
    boolean unmark(Block block) {
        Chunk chunk = block.getChunk();
        PersistentDataContainer data = chunk.getPersistentDataContainer();
        int[] placed = data.get(key, PersistentDataType.INTEGER_ARRAY);
        if (placed == null) {
            return false;
        }
        int i = Arrays.binarySearch(placed, pack(block));
        if (i < 0) {
            return false;
        }
        if (placed.length == 1) {
            data.remove(key);
        } else {
            int[] fewer = new int[placed.length - 1];
            System.arraycopy(placed, 0, fewer, 0, i);
            System.arraycopy(placed, i + 1, fewer, i, placed.length - i - 1);
            data.set(key, PersistentDataType.INTEGER_ARRAY, fewer);
        }
        return true;
    }

    boolean placed(Block block) {
        int[] placed = block.getChunk().getPersistentDataContainer().get(key, PersistentDataType.INTEGER_ARRAY);
        return placed != null && Arrays.binarySearch(placed, pack(block)) >= 0;
    }

    /** Pistons moved these blocks one step: the marks move with them. */
    void moved(List<Block> blocks, BlockFace direction) {
        List<Block> marked = blocks.stream().filter(this::placed).toList();
        for (Block b : marked) {
            unmark(b);
        }
        for (Block b : marked) {
            mark(b.getRelative(direction));
        }
    }

    private static int pack(Block b) {
        return ((b.getY() + 2048) << 8) | ((b.getX() & 15) << 4) | (b.getZ() & 15);
    }
}
