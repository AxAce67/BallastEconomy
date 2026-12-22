package sh.aki.ballast.paper;

import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.Reason;
import sh.aki.ballast.core.Status;

/**
 * A trade between two players on this server. Each sees their own offer on the left and the other's on the right.
 * Offered items are held by the trade until it ends: swapped when both confirm and the money moves, given back
 * otherwise. Any change clears both confirmations.
 */
final class TradeSession {

    private static final int[] MINE = {0, 1, 2, 3, 9, 10, 11, 12, 18, 19, 20, 21, 27, 28, 29, 30};
    private static final int[] THEIRS = {5, 6, 7, 8, 14, 15, 16, 17, 23, 24, 25, 26, 32, 33, 34, 35};
    private static final long[] STEPS = {1, 10, 100, 1000};
    private static final Material[] STEP_ICONS = {Material.GOLD_NUGGET, Material.GOLD_INGOT, Material.GOLD_BLOCK,
            Material.EMERALD_BLOCK};

    private final class Side {
        final Player player;
        final ItemStack[] offer = new ItemStack[MINE.length];
        long money;
        boolean ready;
        Menu menu;

        Side(Player player) {
            this.player = player;
        }
    }

    private final BallastPlugin plugin;
    private final Trades trades;
    private final Side a;
    private final Side b;
    private boolean paying;
    /** How the payment went, set by the worker; read when the server stops in the middle of it. */
    private volatile Status paid;
    private boolean over;

    TradeSession(BallastPlugin plugin, Trades trades, Player a, Player b) {
        this.plugin = plugin;
        this.trades = trades;
        this.a = new Side(a);
        this.b = new Side(b);
    }

    void open() {
        for (Side s : List.of(a, b)) {
            Side other = other(s);
            s.menu = new Menu(6, plugin.messages().get(s.player, "trade.title",
                    Placeholder.unparsed("player", other.player.getName())));
            s.menu.onBottomClick(e -> offer(s, e));
            s.menu.onClose(() -> {
                if (!over && !paying) {
                    cancel(s.player);
                }
            });
        }
        render();
        a.player.openInventory(a.menu.getInventory());
        b.player.openInventory(b.menu.getInventory());
    }

    private Side other(Side s) {
        return s == a ? b : a;
    }

    // --- Changes ----------------------------------------------------------------------------------------------

    /** A click in the player's own inventory puts that stack into their offer. */
    private void offer(Side s, InventoryClickEvent e) {
        if (paying || over) {
            return;
        }
        ItemStack item = e.getCurrentItem();
        if (item == null || item.getType().isAir()) {
            return;
        }
        for (int i = 0; i < s.offer.length; i++) {
            if (s.offer[i] == null) {
                s.offer[i] = item.clone();
                e.getClickedInventory().setItem(e.getSlot(), null);
                changed();
                return;
            }
        }
    }

    private void takeBack(Side s, int index) {
        if (paying || over || s.offer[index] == null) {
            return;
        }
        give(s.player, s.offer[index]);
        s.offer[index] = null;
        changed();
    }

    private void money(Side s, long change) {
        if (paying || over) {
            return;
        }
        long have = 0;
        try {
            have = plugin.accounts().balance(s.player.getUniqueId()).map(Money::amount).orElse(0L);
        } catch (SQLException e) {
            // The balance is in memory for players here; a failure only means no cap this time.
        }
        long next = Math.max(0, Math.min(have, s.money + change));
        if (next != s.money) {
            s.money = next;
            changed();
        }
    }

    private void changed() {
        a.ready = false;
        b.ready = false;
        render();
    }

    private void ready(Side s) {
        if (paying || over) {
            return;
        }
        s.ready = !s.ready;
        render();
        if (a.ready && b.ready) {
            pay();
        }
    }

    // --- Finishing --------------------------------------------------------------------------------------------

    private void pay() {
        paying = true;
        paid = null;
        Accounts accounts = plugin.accounts();
        long fromA = a.money;
        long fromB = b.money;
        accounts.async(() -> {
            Status s = accounts.store().transaction(tx -> {
                Status r = Status.OK;
                if (fromA > 0) {
                    r = tx.transfer(a.player.getUniqueId(), b.player.getUniqueId(), Money.of(fromA), Reason.TRADE,
                            "trade");
                }
                if (r == Status.OK && fromB > 0) {
                    r = tx.transfer(b.player.getUniqueId(), a.player.getUniqueId(), Money.of(fromB), Reason.TRADE,
                            "trade");
                }
                return r;
            }, r -> r == Status.OK);
            paid = s;
            accounts.refresh(a.player.getUniqueId());
            accounts.refresh(b.player.getUniqueId());
            Bukkit.getScheduler().runTask(plugin, () -> finish(s));
        }, () -> {
            if (paid == null) {
                paid = Status.INVALID;
            }
            Bukkit.getScheduler().runTask(plugin, () -> finish(paid));
        });
    }

    private void finish(Status s) {
        if (over || !paying) {
            return;
        }
        paying = false;
        if (s != Status.OK) {
            a.ready = false;
            b.ready = false;
            for (Side side : List.of(a, b)) {
                plugin.messages().send(side.player, s == Status.NOT_ENOUGH ? "trade.no-money" : "error");
            }
            // Closing the menu does nothing while the money moves, so look whether someone did.
            if (!watching(a) || !watching(b)) {
                cancel(null);
                return;
            }
            render();
            return;
        }
        over = true;
        for (Side side : List.of(a, b)) {
            for (ItemStack item : other(side).offer) {
                if (item != null) {
                    deliver(side.player, item);
                }
            }
            side.player.closeInventory();
            plugin.messages().send(side.player, "trade.done", Placeholder.unparsed("player",
                    other(side).player.getName()));
            side.player.playSound(side.player.getLocation(), Sound.ENTITY_VILLAGER_YES, 0.8f, 1f);
        }
        trades.ended(this);
    }

    private static boolean watching(Side s) {
        return s.player.isOnline() && s.player.getOpenInventory().getTopInventory().getHolder(false) == s.menu;
    }

    /**
     * The server is stopping. If the money is moving, waits for it (the worker is still running) and then swaps
     * or hands back according to how it went, so nobody pays without getting the items. Main thread.
     */
    void stop() {
        if (over) {
            return;
        }
        if (paying) {
            long until = System.currentTimeMillis() + 10_000;
            while (paid == null && System.currentTimeMillis() < until) {
                try {
                    Thread.sleep(10);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            Status s = paid;
            if (s == null) {
                plugin.getLogger().severe("A trade between " + a.player.getName() + " and " + b.player.getName()
                        + " was paying when the server stopped; check their balances. Items go back to their owners.");
                paying = false;
            } else {
                finish(s);
                if (over) {
                    return;
                }
            }
        }
        cancel(null);
    }

    /** Ends the trade without swapping: everyone gets their own items back. */
    void cancel(Player who) {
        if (over) {
            return;
        }
        if (paying && who != null) {
            // The money is moving; finish() decides who gets what and mails it to whoever left.
            return;
        }
        over = true;
        for (Side side : List.of(a, b)) {
            for (ItemStack item : side.offer) {
                if (item != null) {
                    deliver(side.player, item);
                }
            }
            Arrays.fill(side.offer, null);
            if (!side.player.equals(who)) {
                side.player.closeInventory();
            }
            if (who != null) {
                plugin.messages().send(side.player, "trade.cancelled");
            }
        }
        trades.ended(this);
    }

    /** Gives the item, or mails it when the player has left (dropping it where they were without mail). */
    private void deliver(Player player, ItemStack item) {
        Player now = Bukkit.getPlayer(player.getUniqueId());
        if (plugin.market() != null) {
            plugin.market().giveBack(player.getUniqueId(), item);
        } else if (now != null && !now.isDead()) {
            give(now, item);
        } else {
            player.getWorld().dropItemNaturally(player.getLocation(), item.clone());
        }
    }

    private static void give(Player player, ItemStack item) {
        Map<Integer, ItemStack> left = player.getInventory().addItem(item.clone());
        for (ItemStack rest : left.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), rest);
        }
    }

    // --- Drawing ----------------------------------------------------------------------------------------------

    private void render() {
        for (Side s : List.of(a, b)) {
            draw(s);
        }
    }

    private void draw(Side s) {
        Messages m = plugin.messages();
        Accounts accounts = plugin.accounts();
        Side o = other(s);
        Menu menu = s.menu;
        Player p = s.player;
        for (int i = 0; i < MINE.length; i++) {
            int index = i;
            menu.set(MINE[i], s.offer[i], s.offer[i] == null ? null : e -> takeBack(s, index));
            menu.set(THEIRS[i], o.offer[i], null);
        }
        ItemStack wall = MarketMenu.button(Material.GRAY_STAINED_GLASS_PANE, Component.text(" "));
        for (int slot : new int[] {4, 13, 22, 31, 41, 42, 43, 45, 46, 48, 50, 52, 53}) {
            menu.set(slot, wall, null);
        }
        for (int i = 0; i < STEPS.length; i++) {
            long step = STEPS[i];
            menu.set(36 + i, MarketMenu.button(STEP_ICONS[i], m.get(p, "trade.money.step",
                    Placeholder.unparsed("amount", accounts.format(Money.of(step)))), m.get(p, "trade.money.hint")),
                    e -> money(s, e.isRightClick() ? -step : step));
        }
        menu.set(40, MarketMenu.button(Material.SUNFLOWER, m.get(p, "trade.money.mine",
                Placeholder.unparsed("amount", accounts.format(Money.of(s.money))))), null);
        menu.set(44, MarketMenu.button(Material.SUNFLOWER, m.get(p, "trade.money.theirs",
                Placeholder.unparsed("amount", accounts.format(Money.of(o.money))))), null);
        menu.set(47, MarketMenu.button(s.ready ? Material.LIME_CONCRETE : Material.YELLOW_CONCRETE,
                m.get(p, s.ready ? "trade.ready.mine" : "trade.ready.click")), e -> ready(s));
        menu.set(49, MarketMenu.button(Material.BARRIER, m.get(p, "trade.cancel")), e -> {
            p.closeInventory();
        });
        menu.set(51, MarketMenu.button(o.ready ? Material.LIME_CONCRETE : Material.GRAY_CONCRETE,
                m.get(p, o.ready ? "trade.ready.theirs" : "trade.waiting",
                        Placeholder.unparsed("player", o.player.getName()))), null);
        Objects.requireNonNull(menu);
    }
}
