package sh.aki.ballast.core.jobs;

/**
 * How levels work. Level n needs {@code base * n^exponent} xp to reach n + 1, and pays
 * {@code 1 + bonusPerLevel * (n - 1)} times the base reward.
 */
public record Leveling(int maxLevel, double base, double exponent, double bonusPerLevel) {

    public static final Leveling DEFAULT = new Leveling(100, 100, 1.6, 0.01);

    public Leveling {
        if (maxLevel < 1 || !(base > 0) || !(exponent >= 0) || !(bonusPerLevel >= 0)) {
            throw new IllegalArgumentException("invalid leveling");
        }
    }

    /** The xp needed to go from {@code level} to the next. */
    public double needed(int level) {
        return base * Math.pow(level, exponent);
    }

    public double bonus(int level) {
        return 1 + bonusPerLevel * (level - 1);
    }
}
