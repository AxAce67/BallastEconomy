package sh.aki.ballast.core.jobs;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import sh.aki.ballast.core.EconomyStore;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.Reason;
import sh.aki.ballast.core.Status;

/** Quests and how far players are with them. A quest pays once, in the same transaction that marks it done. */
public final class QuestStore {

    private final EconomyStore store;
    private final String quests;

    public QuestStore(EconomyStore store) {
        this.store = store;
        this.quests = store.table("quests");
    }

    public void migrate() throws SQLException {
        store.transaction(tx -> {
            try (Statement s = tx.connection().createStatement()) {
                store.dialect().createTable(s, quests,
                        "player CHAR(36) NOT NULL, "
                                + "period VARCHAR(16) NOT NULL, "
                                + "slot INT NOT NULL, "
                                + "job VARCHAR(32) NOT NULL, "
                                + "action VARCHAR(16) NOT NULL, "
                                + "target VARCHAR(64) NOT NULL, "
                                + "needed INT NOT NULL, "
                                + "progress INT NOT NULL, "
                                + "reward BIGINT NOT NULL, "
                                + "done INT NOT NULL, "
                                + "first_day BIGINT NOT NULL, "
                                + "PRIMARY KEY (player, period, slot)");
            }
            return true;
        }, ok -> true);
    }

    /** A player's quests for these periods. */
    public List<Quest> load(UUID player, List<String> periods) throws SQLException {
        List<Quest> out = new ArrayList<>();
        try (Connection c = store.connection(); PreparedStatement ps = c.prepareStatement(
                "SELECT period, slot, job, action, target, needed, progress, reward, done FROM " + quests
                        + " WHERE player = ? AND period = ? ORDER BY slot")) {
            for (String period : periods) {
                ps.setString(1, player.toString());
                ps.setString(2, period);
                try (ResultSet r = ps.executeQuery()) {
                    while (r.next()) {
                        out.add(new Quest(player, r.getString(1), r.getInt(2), r.getString(3),
                                ActionType.valueOf(r.getString(4).toUpperCase(Locale.ROOT)), r.getString(5),
                                r.getInt(6), r.getInt(7), Money.of(r.getLong(8)), r.getInt(9) != 0));
                    }
                }
            }
        }
        return out;
    }

    /** Saves new quests; ones already there (made on another server first) are kept as they are. */
    public void create(List<Quest> list) throws SQLException {
        if (list.isEmpty()) {
            return;
        }
        store.transaction(tx -> {
            try (PreparedStatement ps = tx.connection().prepareStatement(store.dialect().insertIfAbsent(quests,
                    "player, period, slot, job, action, target, needed, progress, reward, done, first_day",
                    "?, ?, ?, ?, ?, ?, ?, 0, ?, 0, ?"))) {
                for (Quest q : list) {
                    ps.setString(1, q.player().toString());
                    ps.setString(2, q.period());
                    ps.setInt(3, q.slot());
                    ps.setString(4, q.job());
                    ps.setString(5, q.action().key());
                    ps.setString(6, q.target().length() > 64 ? q.target().substring(0, 64) : q.target());
                    ps.setInt(7, q.needed());
                    ps.setLong(8, q.reward().amount());
                    ps.setLong(9, Quest.firstDay(q.period()));
                    ps.executeUpdate();
                }
            }
            return true;
        }, ok -> true);
    }

    /** Saves progress on quests not yet done. Never goes backwards. */
    public void progress(List<Quest> list) throws SQLException {
        if (list.isEmpty()) {
            return;
        }
        store.transaction(tx -> {
            try (PreparedStatement ps = tx.connection().prepareStatement("UPDATE " + quests
                    + " SET progress = ? WHERE player = ? AND period = ? AND slot = ? AND done = 0 AND progress < ?")) {
                for (Quest q : list) {
                    ps.setInt(1, q.progress());
                    ps.setString(2, q.player().toString());
                    ps.setString(3, q.period());
                    ps.setInt(4, q.slot());
                    ps.setInt(5, q.progress());
                    ps.executeUpdate();
                }
            }
            return true;
        }, ok -> true);
    }

    /** Marks a quest done and pays its reward. NO_ACCOUNT: it was already done. */
    public Status complete(Quest q) throws SQLException {
        return store.transaction(tx -> {
            try (PreparedStatement ps = tx.connection().prepareStatement("UPDATE " + quests
                    + " SET done = 1, progress = needed WHERE player = ? AND period = ? AND slot = ? AND done = 0")) {
                ps.setString(1, q.player().toString());
                ps.setString(2, q.period());
                ps.setInt(3, q.slot());
                if (ps.executeUpdate() != 1) {
                    return Status.NO_ACCOUNT;
                }
            }
            if (q.reward().amount() <= 0) {
                return Status.OK;
            }
            return tx.deposit(q.player(), q.reward(), Reason.JOB, "quest:" + q.job() + ":" + q.period());
        }, s -> s == Status.OK);
    }

    /** Forgets quests from periods that started before this day. */
    public int forget(long beforeDay) throws SQLException {
        return store.transaction(tx -> {
            try (PreparedStatement ps = tx.connection().prepareStatement(
                    "DELETE FROM " + quests + " WHERE first_day < ?")) {
                ps.setLong(1, beforeDay);
                return ps.executeUpdate();
            }
        }, n -> true);
    }
}
