package sh.aki.ballast.paper;

import java.sql.SQLException;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import sh.aki.ballast.core.Account;
import sh.aki.ballast.core.LedgerEntry;
import sh.aki.ballast.core.Reason;

/**
 * Hears about money that moved on other servers sharing the database, by reading new ledger entries: keeps the
 * balances in memory up to date and tells players here about payments they got.
 *
 * <p>Entries can become visible slightly out of id order (two servers committing at once), so a window of recent
 * ids is read again each time and the ones already handled are skipped.
 */
final class LedgerWatcher implements Runnable {

    /**
     * Ids are handed out when a transaction starts but seen when it commits, so a slow one on another server can
     * appear below the newest id already read. Reading this far back again catches it; {@code seen} skips repeats.
     */
    private static final long WINDOW = 200;
    private static final int KEEP = 2_000;

    private final Accounts accounts;
    private final Supplier<Messages> messages;
    private final String server;
    private final Set<Long> seen = new LinkedHashSet<>();
    private long newest;

    LedgerWatcher(Accounts accounts, Supplier<Messages> messages, String server) throws SQLException {
        this.accounts = accounts;
        this.messages = messages;
        this.server = server;
        newest = accounts.store().lastId();
        for (LedgerEntry e : accounts.store().after(Math.max(0, newest - WINDOW), 1_000)) {
            seen.add(e.id());
        }
    }

    @Override
    public void run() {
        try {
            check();
        } catch (SQLException e) {
            throw new IllegalStateException("Could not read new ledger entries", e);
        }
    }

    /** Tells players here about money that moved on other servers, and refreshes their cached balances. */
    private void check() throws SQLException {
        List<LedgerEntry> entries = accounts.store().after(Math.max(0, newest - WINDOW), 500);
        Set<UUID> touched = new HashSet<>();
        for (LedgerEntry e : entries) {
            if (!seen.add(e.id())) {
                continue;
            }
            newest = Math.max(newest, e.id());
            if (server.equals(e.server())) {
                continue;
            }
            for (UUID id : new UUID[] {e.payer(), e.payee()}) {
                if (id != null && Bukkit.getPlayer(id) != null) {
                    touched.add(id);
                }
            }
            if (e.reason() == Reason.MARKET && e.payee() != null) {
                Player seller = Bukkit.getPlayer(e.payee());
                if (seller != null) {
                    String note = String.valueOf(e.note());
                    boolean shop = note.startsWith("shop:");
                    messages.get().send(seller, shop ? "shop.sold" : "market.sold",
                            Placeholder.unparsed("item", shop ? note.substring(5) : note),
                            Placeholder.unparsed("amount", accounts.format(e.amount())));
                }
            }
            if (e.reason() == Reason.AUCTION && e.payee() != null && String.valueOf(e.note()).startsWith("outbid:")) {
                Player before = Bukkit.getPlayer(e.payee());
                if (before != null) {
                    messages.get().send(before, "auction.outbid",
                            Placeholder.unparsed("item", e.note().substring(7)));
                }
            }
            if (e.reason() == Reason.PAY && e.payee() != null) {
                Player receiver = Bukkit.getPlayer(e.payee());
                if (receiver != null) {
                    String payer = accounts.store().account(e.payer()).map(Account::name).orElse("?");
                    messages.get().send(receiver, "pay.received",
                            Placeholder.unparsed("amount", accounts.format(e.amount())),
                            Placeholder.unparsed("player", payer));
                }
            }
        }
        for (UUID id : touched) {
            accounts.refresh(id);
        }
        for (Iterator<Long> it = seen.iterator(); seen.size() > KEEP && it.hasNext(); ) {
            it.next();
            it.remove();
        }
    }
}
