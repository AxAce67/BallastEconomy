package sh.aki.ballast.core.tuning;

/**
 * What the measurements say about one value.
 *
 * @param desired where the value should be, or NaN without enough data
 * @param measured the measured figure (points or money an hour), for the report
 * @param target the figure aimed for
 * @param minutes how much play the measurement rests on
 */
public record Reading(String key, double desired, double measured, double target, long minutes) {

    public boolean enough() {
        return !Double.isNaN(desired);
    }
}
