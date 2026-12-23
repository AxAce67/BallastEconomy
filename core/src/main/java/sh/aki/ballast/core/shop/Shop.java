package sh.aki.ballast.core.shop;

import java.util.UUID;
import sh.aki.ballast.core.Money;

/**
 * A chest shop. {@code amount} of the item is sold (or bought) for {@code price} each time.
 *
 * @param onMap   the owner wants it on the web map
 * @param selling true when the shop sells to players, false when it buys from them
 */
public record Shop(long id, UUID owner, String ownerName, String server, String world, int x, int y, int z,
        String item, String key, String name, int amount, Money price, boolean selling, boolean onMap) {
}
