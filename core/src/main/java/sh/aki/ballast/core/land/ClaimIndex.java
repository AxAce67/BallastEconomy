package sh.aki.ballast.core.land;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongConsumer;

/**
 * Finds the land at a block quickly: claims are filed under every 16×16 chunk they touch. Not thread safe; the
 * server keeps it on the main thread.
 */
public final class ClaimIndex {

    private final Map<String, Map<Long, List<Claim>>> worlds = new HashMap<>();
    private final Map<Long, Claim> byId = new HashMap<>();

    public void put(Claim claim) {
        remove(claim.id());
        byId.put(claim.id(), claim);
        Map<Long, List<Claim>> chunks = worlds.computeIfAbsent(claim.box().world(), w -> new HashMap<>());
        forChunks(claim.box(), key -> chunks.computeIfAbsent(key, k -> new ArrayList<>(1)).add(claim));
    }

    public void remove(long id) {
        Claim old = byId.remove(id);
        if (old == null) {
            return;
        }
        Map<Long, List<Claim>> chunks = worlds.get(old.box().world());
        forChunks(old.box(), key -> {
            List<Claim> list = chunks.get(key);
            if (list != null) {
                list.removeIf(c -> c.id() == id);
                if (list.isEmpty()) {
                    chunks.remove(key);
                }
            }
        });
    }

    public void clear() {
        worlds.clear();
        byId.clear();
    }

    /** The land at a block, or null for wilderness. */
    public Claim at(String world, int x, int z) {
        Map<Long, List<Claim>> chunks = worlds.get(world);
        if (chunks == null) {
            return null;
        }
        List<Claim> list = chunks.get(key(x >> 4, z >> 4));
        if (list == null) {
            return null;
        }
        for (Claim c : list) {
            if (c.box().contains(world, x, z)) {
                return c;
            }
        }
        return null;
    }

    public Claim get(long id) {
        return byId.get(id);
    }

    public List<Claim> all() {
        return List.copyOf(byId.values());
    }

    /** Claims closer to the box than {@code gap} blocks. */
    public List<Claim> near(Box box, int gap) {
        Map<Long, List<Claim>> chunks = worlds.get(box.world());
        if (chunks == null) {
            return List.of();
        }
        Set<Claim> found = new HashSet<>();
        Box wide = new Box(box.world(), box.minX() - gap, box.minZ() - gap, box.maxX() + gap, box.maxZ() + gap);
        forChunks(wide, key -> {
            List<Claim> list = chunks.get(key);
            if (list != null) {
                for (Claim c : list) {
                    if (c.box().near(box, gap)) {
                        found.add(c);
                    }
                }
            }
        });
        return List.copyOf(found);
    }

    private static void forChunks(Box b, LongConsumer action) {
        for (int cx = b.minX() >> 4; cx <= b.maxX() >> 4; cx++) {
            for (int cz = b.minZ() >> 4; cz <= b.maxZ() >> 4; cz++) {
                action.accept(key(cx, cz));
            }
        }
    }

    private static long key(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xffffffffL);
    }
}
