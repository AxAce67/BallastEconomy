package sh.aki.ballast.core.jobs;

import java.util.Locale;

/** What a player did. The target is a block, item or entity key, e.g. "diamond_ore" or "zombie". */
public enum ActionType {
    /** Broke a block that was not placed by a player. */
    BREAK,
    /** Placed a block. */
    PLACE,
    /** Broke a fully grown crop. */
    HARVEST,
    /** Killed a mob that did not come from a spawner. */
    KILL,
    /** Caught something with a fishing rod. */
    FISH,
    /** Crafted an item. */
    CRAFT,
    /** Took smelted items out of a furnace. */
    SMELT,
    /** Brewed a potion. */
    BREW,
    /** Enchanted at a table; the reward is per level spent, target "*". */
    ENCHANT,
    /** Bred two animals. */
    BREED,
    /** Tamed an animal. */
    TAME,
    /** Sheared an animal. */
    SHEAR,
    /** Traded with a villager; the target is the item bought. */
    TRADE,
    /** Was the first to enter a chunk; target "chunk". */
    EXPLORE;

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }
}
