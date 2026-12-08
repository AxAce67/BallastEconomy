package sh.aki.ballast.core.jobs;

/**
 * What one action is worth. Points turn into money at the job's rate, so a job's rewards can be retuned by
 * changing one number; xp raises the job's level.
 */
public record Reward(double points, double xp) {

    public Reward {
        if (!(points >= 0) || !(xp >= 0)) {
            throw new IllegalArgumentException("rewards cannot be negative");
        }
    }
}
