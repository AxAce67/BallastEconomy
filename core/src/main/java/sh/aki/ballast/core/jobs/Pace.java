package sh.aki.ballast.core.jobs;

/**
 * Keeps rewards near a normal pace. Within any minute, points up to {@code cap} pay in full and points beyond it
 * pay a tenth, so farms and macros that act far faster than a player gain little.
 */
public final class Pace {

    static final double BEYOND = 0.1;
    private static final int BUCKETS = 6;
    private static final long BUCKET_MILLIS = 10_000;

    private final long[] starts = new long[BUCKETS];
    private final double[] points = new double[BUCKETS];

    /** Records {@code raw} points now and returns how many of them count. */
    public double admit(long now, double raw, double cap) {
        long bucket = now / BUCKET_MILLIS;
        int i = (int) (bucket % BUCKETS);
        if (starts[i] != bucket) {
            starts[i] = bucket;
            points[i] = 0;
        }
        double recent = 0;
        for (int j = 0; j < BUCKETS; j++) {
            if (bucket - starts[j] < BUCKETS) {
                recent += points[j];
            }
        }
        points[i] += raw;
        double full = Math.max(0, Math.min(raw, cap - recent));
        return full + (raw - full) * BEYOND;
    }
}
