package sh.aki.ballast.core.tuning;

/**
 * One value the economy can be tuned by: a multiplier on something (1.0 = as worked out from the targets).
 *
 * @param key "job.miner", "land"
 */
public record Knob(String key, double value, Mode mode, long updated) {

    public static Knob fresh(String key) {
        return new Knob(key, 1.0, Mode.FIXED, 0);
    }
}
