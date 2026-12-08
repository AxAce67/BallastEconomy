package sh.aki.ballast.core.tuning;

/** How a value is looked after. */
public enum Mode {
    /** Kept as it is; drift from the target is only reported. */
    FIXED,
    /** Moved a little each day toward the target. */
    AUTO,
    /** Set by hand; never moved, never reported. */
    MANUAL
}
