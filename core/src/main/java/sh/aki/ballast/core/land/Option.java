package sh.aki.ballast.core.land;

/** Settings for a whole piece of land, for everyone. All off unless turned on. */
public enum Option {
    /** Players can fight here. */
    PVP,
    /** Explosions break blocks here. */
    EXPLOSIONS,
    /** Fire spreads and burns blocks here. */
    FIRE,
    /** Mobs (endermen, ravagers, withers) change blocks here. */
    MOB_GRIEF
}
