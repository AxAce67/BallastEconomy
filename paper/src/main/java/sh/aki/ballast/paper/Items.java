package sh.aki.ballast.paper;

import java.util.Base64;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/** Items as text for the database, and plain names for searching. */
final class Items {

    private Items() {
    }

    static String encode(ItemStack item) {
        return Base64.getEncoder().encodeToString(item.serializeAsBytes());
    }

    static ItemStack decode(String data) {
        return ItemStack.deserializeBytes(Base64.getDecoder().decode(data));
    }

    /** The item, or null when this server can't read it (made on a newer Minecraft, say). */
    static ItemStack decodeOrNull(String data) {
        try {
            return decode(data);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The item to show in a menu: a barrier with its name when this server can't read it. */
    static ItemStack icon(String data, String name) {
        ItemStack item = decodeOrNull(data);
        return item != null ? item : MarketMenu.button(Material.BARRIER, Component.text(String.valueOf(name)));
    }

    static String key(ItemStack item) {
        return item.getType().getKey().getKey();
    }

    /** What to call the item in messages: its custom name, else its name in the language of the reader's game. */
    static Component shown(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        return meta != null && meta.hasDisplayName() ? Component.text(name(item)) : Component.translatable(item);
    }

    /** The custom name if it has one, else the item's id in words ("Diamond Sword"). */
    static String name(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasDisplayName()) {
            return PlainTextComponentSerializer.plainText().serialize(meta.displayName());
        }
        StringBuilder out = new StringBuilder();
        for (String word : key(item).split("_")) {
            if (!word.isEmpty()) {
                out.append(out.isEmpty() ? "" : " ").append(word.substring(0, 1).toUpperCase(Locale.ROOT))
                        .append(word.substring(1));
            }
        }
        return out.toString();
    }
}
