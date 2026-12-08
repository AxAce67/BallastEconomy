package sh.aki.ballast.core;

/** How a change to balances went. Nothing is changed unless it is {@link #OK}. */
public enum Status {
    OK,
    /** The payer does not have enough. */
    NOT_ENOUGH,
    /** There is no account for one of the players. */
    NO_ACCOUNT,
    /** The balance would go past the largest amount that can be stored. */
    TOO_MUCH,
    /** A zero amount, or paying yourself. */
    INVALID
}
