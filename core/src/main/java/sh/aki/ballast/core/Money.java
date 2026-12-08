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

    public boolean covers(Money other) {
        return amount >= other.amount;
    }

    @Override
    public int compareTo(Money other) {
        return Long.compare(amount, other.amount);
    }
}
