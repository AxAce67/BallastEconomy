package sh.aki.ballast.core.land;

/** A column of land: whole blocks from minX to maxX and minZ to maxZ (inclusive), from bedrock to sky. */
public record Box(String world, int minX, int minZ, int maxX, int maxZ) {

    public Box {
        if (minX > maxX || minZ > maxZ) {
            throw new IllegalArgumentException("min corner past max corner");
        }
    }

    /** The box between two corners, in any order. */
    public static Box of(String world, int x1, int z1, int x2, int z2) {
        return new Box(world, Math.min(x1, x2), Math.min(z1, z2), Math.max(x1, x2), Math.max(z1, z2));
    }

    public int width() {
        return maxX - minX + 1;
    }

    public int length() {
        return maxZ - minZ + 1;
    }

    public long area() {
        return (long) width() * length();
    }

    public boolean contains(String world, int x, int z) {
        return this.world.equals(world) && x >= minX && x <= maxX && z >= minZ && z <= maxZ;
    }

    /** True when the boxes are in the same world and closer than {@code gap} blocks (0: when they overlap). */
    public boolean near(Box o, int gap) {
        return world.equals(o.world) && minX - gap <= o.maxX && o.minX - gap <= maxX && minZ - gap <= o.maxZ
                && o.minZ - gap <= maxZ;
    }
}
