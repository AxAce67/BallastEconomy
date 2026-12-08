package sh.aki.ballast.core.tuning;

/**
 * The fixed rules for moving a value toward where the measurements say it should be: no more than
 * {@code maxDailyChange} a day, never outside [min, max]. No guessing: the same data always gives the same step.
 *
 * @param maxDailyChange 0.05: at most 5% a day
 * @param settled a value within this share of where it should be counts as settled
 * @param warnAt drift beyond this share is reported for fixed values
 */
public record Rules(double maxDailyChange, double settled, double warnAt, double min, double max) {

    /** Where a value would go today, given where the data says it should be. */
    public double step(double current, double desired) {
        double target = Math.max(min, Math.min(max, desired));
        double low = current * (1 - maxDailyChange);
        double high = current * (1 + maxDailyChange);
        return round(Math.max(low, Math.min(high, target)));
    }

    /** How far the value is from where it should be: +0.2 means it should be 20% higher. */
    public double drift(double current, double desired) {
        double target = Math.max(min, Math.min(max, desired));
        return current <= 0 ? 0 : target / current - 1;
    }

    public boolean isSettled(double current, double desired) {
        return Math.abs(drift(current, desired)) <= settled;
    }

    public boolean isOff(double current, double desired) {
        return Math.abs(drift(current, desired)) > warnAt;
    }

    /** Four decimal places, so stored values stay readable. */
    static double round(double v) {
        return Math.round(v * 10_000) / 10_000.0;
    }
}
