package sh.aki.ballast.core.jobs;

/** A player's progress in one job. Not thread safe; owned by whoever handles that player. */
public final class Membership {

    private final String job;
    private int level;
    private double xp;
    private boolean active;

    public Membership(String job, int level, double xp, boolean active) {
        this.job = job;
        this.level = Math.max(1, level);
        this.xp = Math.max(0, xp);
        this.active = active;
    }

    public String job() {
        return job;
    }

    public int level() {
        return level;
    }

    public double xp() {
        return xp;
    }

    public boolean active() {
        return active;
    }

    public void active(boolean active) {
        this.active = active;
    }

    /** Adds xp and returns how many levels were gained. At the top level, xp stops at the last threshold. */
    public int addXp(double amount, Leveling leveling) {
        int gained = 0;
        xp += amount;
        while (level < leveling.maxLevel() && xp >= leveling.needed(level)) {
            xp -= leveling.needed(level);
            level++;
            gained++;
        }
        if (level >= leveling.maxLevel()) {
            xp = Math.min(xp, leveling.needed(level));
        }
        return gained;
    }

    /** How far to the next level, from 0 to 1. */
    public double progress(Leveling leveling) {
        return Math.min(1, xp / leveling.needed(level));
    }
}
