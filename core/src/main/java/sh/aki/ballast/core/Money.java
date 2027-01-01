package sh.aki.ballast.core;

/**
 * An amount of money. Whole units only, so sums never drift and every amount reads the same everywhere.
 * Never negative: a balance that would go below zero is refused, not stored.
 */
public record Money(long amount) implements Comparable<Money> {

    public static final Money ZERO = new Money(0);

    public Money {
        if (amount < 0) {
            throw new IllegalArgumentException("money cannot be negative: " + amount);
        }
    }

    public static Money of(long amount) {
        return new Money(amount);
    }

    public Money plus(Money other) {
        return new Money(Math.addExact(amount, other.amount));
    }

    /** Throws if this is less than {@code other}; check {@link #covers} first. */
    public Money minus(Money other) {
        return new Money(Math.subtractExact(amount, other.amount));
    }

    /**
     * The part of {@code amount} a fee or share of {@code rate} takes, rounded down, and never more than the whole.
     * The one place this is worked out, so what a player is told always matches what was paid.
     */
    public static long cut(long amount, double rate) {
        if (amount <= 0 || !(rate > 0)) return 0;
        if (rate >= 1) return amount;
        return java.math.BigDecimal.valueOf(rate).multiply(java.math.BigDecimal.valueOf(amount)).longValue();
    }

    public boolean covers(Money other) {
        return amount >= other.amount;
    }

    @Override
    public int compareTo(Money other) {
        return Long.compare(amount, other.amount);
    }
}
