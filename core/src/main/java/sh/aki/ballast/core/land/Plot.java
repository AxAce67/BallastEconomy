package sh.aki.ballast.core.land;

import java.util.UUID;
import sh.aki.ballast.core.Money;

/**
 * A part of someone's land, a box in all three directions, that its owner rents out. The tenant (null while it
 * is free) may do anything inside it until {@code paidUntil}.
 */
public record Plot(long id, long claimId, String name, String world, int minX, int minY, int minZ, int maxX,
        int maxY, int maxZ, Money rent, UUID tenant, String tenantName, long paidUntil) {

    public static Plot of(long claimId, String name, String world, int x1, int y1, int z1, int x2, int y2, int z2,
            Money rent) {
        return new Plot(0, claimId, name, world, Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2),
                Math.max(x1, x2), Math.max(y1, y2), Math.max(z1, z2), rent, null, null, 0);
    }

    public boolean contains(String w, int x, int y, int z) {
        return world.equals(w) && x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    public boolean overlaps(Plot o) {
        return world.equals(o.world) && minX <= o.maxX && o.minX <= maxX && minY <= o.maxY && o.minY <= maxY
                && minZ <= o.maxZ && o.minZ <= maxZ;
    }

    /** Inside the land, top to bottom of the box included. */
    public boolean within(Box land) {
        return land.contains(world, minX, minZ) && land.contains(world, maxX, maxZ);
    }

    public boolean rented(long now) {
        return tenant != null && paidUntil > now;
    }

    public long volume() {
        return (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
    }

    public Plot withId(long newId) {
        return new Plot(newId, claimId, name, world, minX, minY, minZ, maxX, maxY, maxZ, rent, tenant, tenantName,
                paidUntil);
    }

    public Plot withTenant(UUID who, String whoName, long until) {
        return new Plot(id, claimId, name, world, minX, minY, minZ, maxX, maxY, maxZ, rent, who, whoName, until);
    }
}
