package sh.aki.ballast.core.jobs;

/** What a job paid over some days: money, points and the minutes players spent working in it. */
public record JobStats(String job, long money, double points, long minutes) {

    /** Money per hour of work, or 0 with no work recorded. */
    public double hourly() {
        return minutes == 0 ? 0 : money * 60.0 / minutes;
    }
}
