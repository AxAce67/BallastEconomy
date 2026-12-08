package sh.aki.ballast.core.land;

/** Things a member or visitor may be allowed to do on someone's land. */
public enum Flag {
    /** Break and place blocks, buckets, item frames, armor stands. */
    BUILD,
    /** Open chests, barrels, furnaces and other blocks that hold items. */
    CONTAINERS,
    /** Doors, trapdoors and fence gates. */
    DOORS,
    /** Buttons, levers, pressure plates, repeaters and the like. */
    REDSTONE,
    /** Other blocks you use: beds, crafting tables, anvils, note blocks, cauldrons. */
    USE,
    /** Hurt, breed, lead, shear or milk animals. */
    ANIMALS,
    /** Ride, place and break boats and minecarts. */
    VEHICLES,
    /** Walk in. */
    ENTER
}
