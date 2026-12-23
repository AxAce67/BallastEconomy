package sh.aki.ballast.paper;

import io.papermc.paper.registry.data.dialog.input.DialogInput;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import sh.aki.ballast.core.market.Listing;
import sh.aki.ballast.core.market.Mail;
import sh.aki.ballast.core.market.MarketStore.Sort;

/** The market screens: browsing (with sort, filter and search), your listings, and your mailbox. */
final class MarketMenu {

    /** What the browse screen shows. */
    record View(int page, Sort sort, String key, String search) {
        static final View FIRST = new View(0, Sort.NEWEST, null, null);
    }

    private static final int PAGE = 45;

    private final BallastPlugin plugin;

    MarketMenu(BallastPlugin plugin) {
        this.plugin = plugin;
    }

    void browse(Player player, View view) {
        Market market = plugin.market();
        plugin.accounts().async(() -> {
            List<Listing> found = market.store().browse(view.key(), view.search(),
                    view.search() == null ? List.of() : plugin.japaneseNames().matching(view.search()), view.sort(),
                    view.page() * PAGE, PAGE + 1);
            int mail = market.store().mailCount(player.getUniqueId());
            Bukkit.getScheduler().runTask(plugin, () -> showBrowse(player, view, found, mail));
        }, () -> plugin.messages().send(player, "error"));
    }

    private void showBrowse(Player player, View view, List<Listing> found, int mail) {
        Messages m = plugin.messages();
        Menu menu = new Menu(6, m.get(player, "market.title"));
        for (int i = 0; i < Math.min(PAGE, found.size()); i++) {
            Listing l = found.get(i);
            boolean own = l.seller().equals(player.getUniqueId());
            menu.set(i, listingIcon(player, l, own ? "market.click.cancel" : "market.click.buy"), click -> {
                if (click.isShiftClick()) {
                    ItemStack item = Items.decodeOrNull(l.item());
                    if (item != null) {
                        new PriceMenu(plugin).open(player, item, false);
                    }
                    return;
                }
                player.closeInventory();
                if (own) {
                    plugin.market().cancel(player, l);
                } else {
                    plugin.market().buy(player, l);
                }
            });
        }
        if (view.page() > 0) {
            menu.set(45, button(Material.ARROW, m.get(player, "menu.previous")),
                    c -> browse(player, new View(view.page() - 1, view.sort(), view.key(), view.search())));
        }
        if (found.size() > PAGE) {
            menu.set(53, button(Material.ARROW, m.get(player, "menu.next")),
                    c -> browse(player, new View(view.page() + 1, view.sort(), view.key(), view.search())));
        }
        Sort next = view.sort() == Sort.NEWEST ? Sort.CHEAPEST : Sort.NEWEST;
        menu.set(46, button(Material.HOPPER, m.get(player, view.sort() == Sort.NEWEST ? "market.sort.newest"
                : "market.sort.cheapest"), m.get(player, "market.sort.hint")),
                c -> browse(player, new View(0, next, view.key(), view.search())));
        if (view.key() != null || view.search() != null) {
            menu.set(47, button(Material.BARRIER, m.get(player, "market.filter.clear")),
                    c -> browse(player, View.FIRST));
        } else {
            menu.set(47, button(Material.SPYGLASS, m.get(player, "market.filter.hand"),
                    m.get(player, "market.filter.hand-hint")), c -> {
                        ItemStack hand = player.getInventory().getItemInMainHand();
                        if (hand.getType().isAir()) {
                            m.send(player, "market.hold-item");
                            return;
                        }
                        browse(player, new View(0, view.sort(), Items.key(hand), null));
                    });
        }
        menu.set(48, button(Material.OAK_SIGN, m.get(player, "market.search")), c -> {
            player.closeInventory();
            plugin.dialogs().form(player, m.get(player, "market.search"), null, List.of(),
                    List.of(DialogInput.text("q", m.get(player, "market.search.label")).maxLength(32).build()),
                    m.get(player, "market.search"), m.get(player, "cancel"), r -> {
                        String q = r.getText("q");
                        browse(player, new View(0, view.sort(), null, q == null || q.isBlank() ? null : q.trim()));
                    });
        });
        menu.set(49, button(Material.EMERALD, m.get(player, "market.sell"), m.get(player, "market.sell.hint")), c -> {
            player.closeInventory();
            plugin.market().sell(player);
        });
        menu.set(50, button(Material.CHEST, m.get(player, "market.mine")), c -> mine(player));
        menu.set(51, button(Material.ENDER_CHEST, m.get(player, "mail.title"),
                m.get(player, "mail.count", Placeholder.unparsed("count", Integer.toString(mail)))),
                c -> mailbox(player));
        if (plugin.auctions() != null) {
            menu.set(52, button(Material.BELL, m.get(player, "auction.title")),
                    c -> plugin.auctions().menu(player, 0, false));
        }
        if (plugin.orders() != null && view.page() == 0) {
            menu.set(45, button(Material.WRITABLE_BOOK, m.get(player, "order.title")),
                    c -> plugin.orders().menu(player, 0, null, false));
        }
        player.openInventory(menu.getInventory());
    }

    void mine(Player player) {
        plugin.accounts().async(() -> {
            List<Listing> mine = plugin.market().store().mine(player.getUniqueId());
            Bukkit.getScheduler().runTask(plugin, () -> {
                Messages m = plugin.messages();
                Menu menu = new Menu(6, m.get(player, "market.mine"));
                for (int i = 0; i < Math.min(PAGE, mine.size()); i++) {
                    Listing l = mine.get(i);
                    menu.set(i, listingIcon(player, l, "market.click.cancel"), c -> {
                        player.closeInventory();
                        plugin.market().cancel(player, l);
                    });
                }
                menu.set(45, button(Material.ARROW, m.get(player, "menu.back")), c -> browse(player, View.FIRST));
                player.openInventory(menu.getInventory());
            });
        }, () -> plugin.messages().send(player, "error"));
    }

    void mailbox(Player player) {
        plugin.accounts().async(() -> {
            List<Mail> mail = plugin.market().store().mail(player.getUniqueId(), PAGE);
            Bukkit.getScheduler().runTask(plugin, () -> {
                Messages m = plugin.messages();
                Menu menu = new Menu(6, m.get(player, "mail.title"));
                for (int i = 0; i < mail.size(); i++) {
                    Mail one = mail.get(i);
                    ItemStack icon = Items.icon(one.item(), one.note());
                    icon.editMeta(meta -> {
                        List<Component> lore = meta.hasLore() ? new ArrayList<>(meta.lore()) : new ArrayList<>();
                        lore.add(Component.empty());
                        lore.add(plain(m.get(player, "mail.click")));
                        meta.lore(lore);
                    });
                    menu.set(i, icon, c -> {
                        if (player.getInventory().firstEmpty() < 0) {
                            m.send(player, "mail.full", Placeholder.unparsed("count", "1"));
                            return;
                        }
                        plugin.market().claim(player, List.of(one));
                        Bukkit.getScheduler().runTaskLater(plugin, () -> mailbox(player), 5);
                    });
                }
                menu.set(45, button(Material.ARROW, m.get(player, "menu.back")), c -> browse(player, View.FIRST));
                if (!mail.isEmpty()) {
                    menu.set(49, button(Material.HOPPER, m.get(player, "mail.take-all")), c -> {
                        player.closeInventory();
                        plugin.market().deliver(player);
                    });
                }
                player.openInventory(menu.getInventory());
            });
        }, () -> plugin.messages().send(player, "error"));
    }

    private ItemStack listingIcon(Player player, Listing l, String clickKey) {
        Messages m = plugin.messages();
        Accounts a = plugin.accounts();
        ItemStack icon = Items.icon(l.item(), l.name());
        icon.editMeta(meta -> {
            List<Component> lore = meta.hasLore() ? new ArrayList<>(meta.lore()) : new ArrayList<>();
            lore.add(Component.empty());
            lore.add(plain(m.get(player, "market.lore.price", Placeholder.unparsed("price", a.format(l.price())),
                    Placeholder.unparsed("unit", a.currency().format(l.price().amount() / (double) l.amount())))));
            lore.add(plain(m.get(player, "market.lore.seller",
                    Placeholder.unparsed("player", String.valueOf(l.sellerName())))));
            lore.add(plain(m.get(player, "market.lore.left",
                    Placeholder.unparsed("time", left(player, l.expires() - System.currentTimeMillis())))));
            lore.add(plain(m.get(player, clickKey)));
            meta.lore(lore);
        });
        return icon;
    }

    private String left(Player player, long millis) {
        Messages m = plugin.messages();
        String lang = m.language(player);
        long minutes = Math.max(0, millis / 60_000);
        long days = minutes / 1440;
        long hours = minutes % 1440 / 60;
        if (days > 0) {
            return m.raw(lang, "time.days-hours").replace("<d>", Long.toString(days)).replace("<h>", Long.toString(hours));
        }
        return m.raw(lang, "time.hours-minutes").replace("<h>", Long.toString(hours))
                .replace("<m>", Long.toString(minutes % 60));
    }

    static ItemStack button(Material type, Component name, Component... lore) {
        ItemStack item = new ItemStack(type);
        item.editMeta(meta -> {
            meta.displayName(plain(name));
            meta.lore(Arrays.stream(lore).map(MarketMenu::plain).toList());
        });
        return item;
    }

    static Component plain(Component c) {
        return c.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }
}
