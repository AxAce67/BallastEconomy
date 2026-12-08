package sh.aki.ballast.core.market;

import java.util.UUID;
import sh.aki.ballast.core.Money;

/**
 * An auction. {@code bid} and {@code bidder} are null until someone bids.
 *
 * @param status ACTIVE, SOLD, UNSOLD or CANCELLED
 */
public record Auction(long id, UUID seller, String sellerName, String item, String key, String name, int amount,
        Money start, Money bid, UUID bidder, String bidderName, long ends, String status) {

    /** The lowest bid accepted now: the start price, or the current bid raised by at least {@code step}. */
    public long minimumBid(double step) {
        if (bid == null) {
            return start.amount();
        }
        return Math.addExact(bid.amount(), Math.max(1, (long) Math.ceil(bid.amount() * step)));
    }
}
