package sh.aki.ballast.paper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import sh.aki.ballast.core.EconomyStore;
import sh.aki.ballast.core.market.DeliveryStore;
import sh.aki.ballast.core.market.DeliveryStore.Parcel;

/** Receipts live in the same player data as the items. Only a new login confirms a disk save. */
final class Deliveries {
    private final BallastPlugin plugin;
    private final NamespacedKey key;
    final DeliveryStore store;

    Deliveries(BallastPlugin plugin, EconomyStore economy) throws IOException, SQLException {
        this.plugin = plugin;
        key = new NamespacedKey(plugin, "deliveries");
        var path = plugin.getDataFolder().toPath().resolve("delivery-node.txt");
        if (Files.notExists(path)) Files.writeString(path, UUID.randomUUID().toString(), StandardOpenOption.CREATE_NEW);
        store = new DeliveryStore(economy, UUID.fromString(Files.readString(path).strip()));
    }

    private List<UUID> receipts(Player player) {
        String raw = player.getPersistentDataContainer().getOrDefault(key, PersistentDataType.STRING, "");
        if (raw.isEmpty()) return List.of();
        return Arrays.stream(raw.split(",")).map(UUID::fromString).toList();
    }

    void resume(Player player, boolean login) {
        UUID owner = player.getUniqueId();
        List<UUID> saved = login ? receipts(player) : List.of();
        plugin.accounts().async(() -> {
            store.acknowledge(owner, saved);
            List<Parcel> pending = store.pending(owner);
            if (!pending.isEmpty() || !saved.isEmpty())
                plugin.onMain(() -> handOver(player, saved, pending));
        }, () -> plugin.messages().send(player, "error"));
    }

    private void handOver(Player player, List<UUID> saved, List<Parcel> pending) {
        if (!player.isOnline() || player.isDead()) return;
        List<UUID> ids = new ArrayList<>(receipts(player));
        ids.removeAll(saved);
        int given = 0;
        int waiting = 0;
        for (Parcel parcel : pending) {
            if (ids.contains(parcel.id())) continue;
            var item = Items.decodeOrNull(parcel.item());
            if (item == null) {
                plugin.messages().send(player, "market.unreadable");
                continue;
            }
            int slot = player.getInventory().firstEmpty();
            if (slot < 0) {
                waiting++;
                continue;
            }
            player.getInventory().setItem(slot, item);
            ids.add(parcel.id());
            given++;
        }
        player.getPersistentDataContainer().set(key, PersistentDataType.STRING,
                String.join(",", ids.stream().map(UUID::toString).toList()));
        if (given > 0) {
            player.saveData();
            plugin.messages().send(player, "mail.received", Placeholder.unparsed("count", Integer.toString(given)));
        }
        if (waiting > 0) plugin.messages().send(player, "mail.full", Placeholder.unparsed("count", Integer.toString(waiting)));
    }
}
