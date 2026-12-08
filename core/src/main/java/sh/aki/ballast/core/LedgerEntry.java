package sh.aki.ballast.core;

import java.util.UUID;

/**
 * One movement of money. {@code payer} is null when money came from the server (a starting balance, a job
 * reward), {@code payee} is null when it went to the server (a tax, a fee).
 */
public record LedgerEntry(long id, long at, UUID payer, UUID payee, Money amount, Reason reason, String server,
        String note) {

    public boolean involves(UUID player) {
        return player.equals(payer) || player.equals(payee);
    }
}
