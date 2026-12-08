package sh.aki.ballast.core.jobs;

/** An event that multiplies job pay for a while: every job, or one ({@code job} not null). */
public record Boost(long id, String job, double multiplier, long starts, long ends, String note) {

    public boolean active(long now) {
        return now >= starts && now < ends;
    }

    public boolean covers(String jobId) {
        return job == null || job.equals(jobId);
    }
}
