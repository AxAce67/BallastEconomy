package sh.aki.ballast.core.market;

import java.util.UUID;
import sh.aki.ballast.core.Money;

/**
 * An item for sale on the market. {@code item} is the item serialized by the server; {@code key} and
 * {@code name} are for searching and lists.
 */
public record Listing(long id, UUID seller, String sellerName, String item, String key, String name, int amount,
        Money price, long created, long expires) {
}
