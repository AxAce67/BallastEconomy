package sh.aki.ballast.core.tuning;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import sh.aki.ballast.core.jobs.JobStats;

/**
 * Turns measurements into today's plan. Jobs: the points players really earn in an hour against the points the
 * job was set up for, so pay per point makes an hour of work worth the income target. Land: what an hour of work
 * really pays against the target, so land keeps costing the same hours of work.
 */
public final class Tuner {

    public static final String LAND = "land";
    /** Fees on the market, auctions, buy orders, shops and land sales. */
    public static final String FEES = "fees";

    /** A change to make (AUTO values). */
    public record Change(String key, double before, double after, String reason) {
    }

    /** A fixed value that is far from where it should be. */
    public record Drift(String key, double value, double drift, String reason) {
    }

    public record Plan(List<Reading> readings, List<Change> changes, List<Drift> drifts, boolean settled) {
    }

    private final Rules jobRules;
    private final Rules landRules;
    private final Rules feeRules;
    private final long minMinutes;

    public Tuner(Rules jobRules, Rules landRules, long minMinutes) {
        this(jobRules, landRules, landRules, minMinutes);
    }

    public Tuner(Rules jobRules, Rules landRules, Rules feeRules, long minMinutes) {
        this.jobRules = jobRules;
        this.landRules = landRules;
        this.feeRules = feeRules;
        this.minMinutes = minMinutes;
    }

    public static String jobKey(String job) {
        return "job." + job;
    }

    /**
     * @param stats totals per job over the measuring window
     * @param pointsPerHour what each job was set up to give in an hour
     */
    public List<Reading> read(List<JobStats> stats, Map<String, Double> pointsPerHour, long hourlyIncome) {
        List<Reading> out = new ArrayList<>();
        long allMinutes = 0;
        long allMoney = 0;
        for (JobStats s : stats) {
            Double planned = pointsPerHour.get(s.job());
            if (planned == null) {
                continue;
            }
            allMinutes += s.minutes();
            allMoney += s.money();
            double measured = s.minutes() == 0 ? 0 : s.points() / (s.minutes() / 60.0);
            boolean enough = s.minutes() >= minMinutes && measured > 0;
            out.add(new Reading(jobKey(s.job()), enough ? planned / measured : Double.NaN, measured, planned,
                    s.minutes()));
        }
        double hourly = allMinutes == 0 ? 0 : allMoney / (allMinutes / 60.0);
        boolean enough = allMinutes >= minMinutes && hourly > 0 && hourlyIncome > 0;
        out.add(new Reading(LAND, enough ? hourly / hourlyIncome : Double.NaN, hourly, hourlyIncome, allMinutes));
        return out;
    }

    /**
     * Fees from how prices moved: rising faster than {@code target} a week calls for higher fees, which take more
     * money out; slower, lower. {@code gain} is how much fees should move in a week per point of difference. The
     * week is a rolling one seen by seven daily runs, so each run asks for a seventh of that.
     *
     * @param weekly prices now against a week ago, less 1 (0.03 = 3% up); NaN when there is no index yet.
     *     The reading keeps it, and the target, in percent.
     * @param sales sales the index rests on, kept as the reading's "minutes"
     */
    public static Reading fees(double current, double weekly, double target, double gain, long sales, long minSales) {
        boolean enough = !Double.isNaN(weekly) && sales >= minSales;
        double desired = enough ? current * Math.max(0.1, 1 + gain * (weekly - target) / 7) : Double.NaN;
        return new Reading(FEES, desired, weekly * 100, target * 100, sales);
    }

    public Plan plan(List<Reading> readings, Map<String, Knob> knobs) {
        List<Change> changes = new ArrayList<>();
        List<Drift> drifts = new ArrayList<>();
        boolean anyAuto = false;
        boolean allSettled = true;
        for (Reading r : readings) {
            Knob k = knobs.getOrDefault(r.key(), Knob.fresh(r.key()));
            Rules rules = r.key().equals(LAND) ? landRules : r.key().equals(FEES) ? feeRules : jobRules;
            if (k.mode() == Mode.AUTO) {
                anyAuto = true;
            }
            if (!r.enough() || k.mode() == Mode.MANUAL) {
                continue;
            }
            // Stored as figures, so each player can read it in their own language.
            String why = r.key().equals(FEES)
                    ? String.format(Locale.ROOT, "prices=%.2f;ptarget=%.2f;sales=%d", r.measured(), r.target(),
                            r.minutes())
                    : String.format(Locale.ROOT, "measured=%.1f;target=%.1f;minutes=%d", r.measured(), r.target(),
                            r.minutes());
            if (k.mode() == Mode.AUTO) {
                if (!rules.isSettled(k.value(), r.desired())) {
                    allSettled = false;
                }
                double next = rules.step(k.value(), r.desired());
                if (Math.abs(next - k.value()) >= 0.0001) {
                    changes.add(new Change(k.key(), k.value(), next, why));
                }
            } else if (rules.isOff(k.value(), r.desired())) {
                drifts.add(new Drift(k.key(), k.value(), rules.drift(k.value(), r.desired()), why));
            }
        }
        return new Plan(readings, changes, drifts, anyAuto && allSettled);
    }
}
