package sh.aki.ballast.paper;

import java.util.Base64;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.Registry;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/** Items as text for the database, and plain names for searching. */
final class Items {

    private static final Pattern NOTE = Pattern.compile("(?:(?:shop|order|refund|bid|outbid):)?(.+)( ×\\d+)");

    private Items() {
    }

    /** Every kind of item by the name {@link #name} gives it. */
    private static final class ByName {
        static final Map<String, Material> ALL = new HashMap<>();

        static {
            for (Material m : Registry.MATERIAL) {
                if (m.isItem()) {
                    ALL.put(words(m.getKey().getKey()), m);
                }
            }
        }
    }

    /** A ledger note such as "shop:Oak Log ×64", with the item in the reader's language. */
    static Component shownNote(String note) {
        Matcher n = NOTE.matcher(note);
        if (!n.matches()) {
            return Component.text(note);
        }
        Material item = ByName.ALL.get(n.group(1));
        return (item != null ? Component.translatable(item) : Component.text(n.group(1)))
                .append(Component.text(n.group(2)));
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

    /** The same for a stored item, with how many when that is more than 0; {@code name} if this server can't read it. */
    static Component shown(String data, String name, int count) {
        ItemStack item = decodeOrNull(data);
        Component shown = item != null ? shown(item) : Component.text(String.valueOf(name));
        return count > 0 ? shown.append(Component.text(" ×" + count)) : shown;
    }

    /** The same as plain text, for the web pages. */
    static String note(String note, JapaneseNames names, String lang) {
        Matcher n = NOTE.matcher(note);
        Material item = n.matches() ? ByName.ALL.get(n.group(1)) : null;
        return item == null ? note : names.of(item.getKey().getKey(), n.group(1), lang) + n.group(2);
    }

    /** The custom name if it has one, else the item's id in words ("Diamond Sword"). */
    static String name(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasDisplayName()) {
            return PlainTextComponentSerializer.plainText().serialize(meta.displayName());
        }
        return words(key(item));
    }

    static String words(String key) {
        StringBuilder out = new StringBuilder();
        for (String word : key.split("_")) {
            if (!word.isEmpty()) {
                out.append(out.isEmpty() ? "" : " ").append(word.substring(0, 1).toUpperCase(Locale.ROOT))
                        .append(word.substring(1));
            }
        }
        return out.toString();
    }
}
