package sh.aki.ballast.core.market;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import sh.aki.ballast.core.EconomyStore;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.Reason;
import sh.aki.ballast.core.Status;

/** Durable handovers for one server's player files. Accessed on its serial accounts worker. */
public final class DeliveryStore {
    public record Parcel(UUID id, UUID owner, String item) {
        public Parcel(UUID owner, String item) {
            this(UUID.randomUUID(), owner, item);
        }
    }

    private final EconomyStore store;
    private final String table;
    private final UUID node;

    public DeliveryStore(EconomyStore store, UUID node) throws SQLException {
        this.store = store;
        this.node = node;
        table = store.table("deliveries");
        store.transaction(tx -> {
            try (var s = tx.connection().createStatement()) {
                store.dialect().createTable(s, table, "id CHAR(36) PRIMARY KEY, node CHAR(36) NOT NULL, "
                        + "owner_id CHAR(36) NOT NULL, item " + store.dialect().longText() + " NOT NULL",
                        table + "_owner (node, owner_id)");
            }
            return true;
        }, ok -> ok);
    }

    private void insert(Connection c, Parcel parcel) throws SQLException {
        try (var p = c.prepareStatement("INSERT INTO " + table + " (id,node,owner_id,item) VALUES (?,?,?,?)")) {
            p.setString(1, parcel.id().toString());
            p.setString(2, node.toString());
            p.setString(3, parcel.owner().toString());
            p.setString(4, parcel.item());
            p.executeUpdate();
        }
    }

    /** Move the item, never just mark it received. Read the payload from the row being claimed. */
    public boolean take(long id, UUID owner) throws SQLException {
        return store.transaction(tx -> {
            Connection c = tx.connection();
            String mail = store.table("mail");
            try (var p = c.prepareStatement("UPDATE " + mail + " SET claimed=1 WHERE id=? AND player=? AND claimed=0")) {
                p.setLong(1, id);
                p.setString(2, owner.toString());
                if (p.executeUpdate() != 1) return false;
            }
            String item;
            try (var p = c.prepareStatement("SELECT item FROM " + mail + " WHERE id=?")) {
                p.setLong(1, id);
                try (var r = p.executeQuery()) {
                    if (!r.next()) throw new SQLException("Missing claimed mail " + id);
                    item = r.getString(1);
                }
            }
            insert(c, new Parcel(owner, item));
            return true;
        }, ok -> ok);
    }

    /** Before payment each player owns their original items, even if the server stops now. */
    public void deposit(List<Parcel> items) throws SQLException {
        store.transaction(tx -> {
            for (Parcel parcel : items) insert(tx.connection(), parcel);
            return true;
        }, ok -> ok);
    }

    public Status exchange(UUID a, UUID b, long fromA, long fromB, List<Parcel> items) throws SQLException {
        return store.transaction(tx -> {
            Status status = Status.OK;
            if (fromA > 0) status = tx.transfer(a, b, Money.of(fromA), Reason.TRADE, "trade");
            if (status == Status.OK && fromB > 0) status = tx.transfer(b, a, Money.of(fromB), Reason.TRADE, "trade");
            if (status != Status.OK) return status;
            try (var p = tx.connection().prepareStatement("UPDATE " + table
                    + " SET owner_id=? WHERE node=? AND owner_id=? AND id=?")) {
                for (Parcel parcel : items) {
                    p.setString(1, (parcel.owner().equals(a) ? b : a).toString());
                    p.setString(2, node.toString());
                    p.setString(3, parcel.owner().toString());
                    p.setString(4, parcel.id().toString());
                    if (p.executeUpdate() != 1) return Status.INVALID;
                }
            }
            return Status.OK;
        }, status -> status == Status.OK);
    }

    public List<Parcel> pending(UUID owner) throws SQLException {
        List<Parcel> list = new ArrayList<>();
        try (Connection c = store.connection(); PreparedStatement p = c.prepareStatement(
                "SELECT id,item FROM " + table + " WHERE node=? AND owner_id=?")) {
            p.setString(1, node.toString());
            p.setString(2, owner.toString());
            try (var r = p.executeQuery()) {
                while (r.next()) list.add(new Parcel(UUID.fromString(r.getString(1)), owner, r.getString(2)));
            }
        }
        return list;
    }

    public void acknowledge(UUID owner, List<UUID> receipts) throws SQLException {
        if (receipts.isEmpty()) return;
        store.transaction(tx -> {
            try (var p = tx.connection().prepareStatement("DELETE FROM " + table
                    + " WHERE node=? AND owner_id=? AND id=?")) {
                for (UUID id : receipts) {
                    p.setString(1, node.toString());
                    p.setString(2, owner.toString());
                    p.setString(3, id.toString());
                    p.executeUpdate();
                }
            }
            return true;
        }, ok -> ok);
    }
}
