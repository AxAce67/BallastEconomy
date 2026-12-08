package sh.aki.ballast.core.market;

import java.util.UUID;
import sh.aki.ballast.core.Money;

/**
 * A standing offer to buy {@code quantity} of an item at {@code unit} each. The money for what is left is held.
 *
 * @param status ACTIVE, FILLED, CANCELLED or EXPIRED
 */
public record BuyOrder(long id, UUID buyer, String buyerName, String item, String key, String name, int quantity,
        int remaining, Money unit, long expires, String status) {
}
