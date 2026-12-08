package sh.aki.ballast.core;

/**
 * How a change went, and the balance afterwards of the player it was about: the payer for payments and
 * withdrawals, the receiver for deposits. {@code balance} is null unless the status is OK.
 */
public record Result(Status status, Money balance) {

    static Result of(Status status) {
        return new Result(status, null);
    }

    public boolean ok() {
        return status == Status.OK;
    }
}
