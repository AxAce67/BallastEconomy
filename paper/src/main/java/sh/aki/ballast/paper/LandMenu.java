package sh.aki.ballast.paper;

import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import sh.aki.ballast.core.Account;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.land.Claim;
import sh.aki.ballast.core.land.Flag;
import sh.aki.ballast.core.land.Option;
import sh.aki.ballast.core.land.Role;

/** The menu for one piece of land: what it is, who may do what, and the owner's buttons. */
final class LandMenu {

    private static final Map<Flag, Material> FLAG_ICONS = Map.of(Flag.BUILD, Material.BRICKS, Flag.CONTAINERS,
            Material.CHEST, Flag.DOORS, Material.OAK_DOOR, Flag.REDSTONE, Material.LEVER, Flag.USE, Material.RED_BED,
            Flag.ANIMALS, Material.WHEAT, Flag.VEHICLES, Material.MINECART, Flag.ENTER, Material.OAK_FENCE_GATE);
    private static final Map<Option, Material> OPTION_ICONS = Map.of(Option.PVP, Material.IRON_SWORD,
            Option.EXPLOSIONS, Material.TNT, Option.FIRE, Material.FLINT_AND_STEEL, Option.MOB_GRIEF,
            Material.CREEPER_HEAD);

    private final BallastPlugin plugin;
    private final Land land;

    LandMenu(BallastPlugin plugin, Land land) {
        this.plugin = plugin;
        this.land = land;
    }

    private Messages m() {
        return plugin.messages();
    }

    private static String key(Enum<?> e) {
        return e.name().toLowerCase(Locale.ROOT);
    }

    void open(Player p, Claim claimSeen) {
        Claim c = land.get(claimSeen.id());
        if (c == null) {
            m().send(p, "land.changed");
            return;
        }
        plugin.accounts().async(() -> {
            int owned = c.serverRun() ? 0 : land.store().count(c.owner());
            Bukkit.getScheduler().runTask(plugin, () -> draw(p, c, land.dailyTax(c, owned)));
        }, () -> m().send(p, "error"));
    }

    private void draw(Player p, Claim c, long tax) {
        Messages m = m();
        boolean manage = land.manages(p, c);
        boolean owner = p.getUniqueId().equals(c.owner()) || c.serverRun() && manage;
        Menu menu = new Menu(6, m.get(p, "land.menu.title", Placeholder.unparsed("land", land.title(p, c))));

        List<Component> info = new ArrayList<>();
        info.add(m.get(p, "land.menu.owner", Placeholder.unparsed("player", c.serverRun()
                ? m.raw(m.language(p), "land.server-land") : String.valueOf(c.ownerName()))));
        info.add(m.get(p, "land.buy.size", Placeholder.unparsed("width", Integer.toString(c.box().width())),
                Placeholder.unparsed("length", Integer.toString(c.box().length())),
                Placeholder.unparsed("area", Long.toString(c.box().area()))));
        info.add(m.get(p, "land.menu.where", Placeholder.unparsed("world", c.box().world()),
                Placeholder.unparsed("x1", Integer.toString(c.box().minX())),
                Placeholder.unparsed("z1", Integer.toString(c.box().minZ())),
                Placeholder.unparsed("x2", Integer.toString(c.box().maxX())),
                Placeholder.unparsed("z2", Integer.toString(c.box().maxZ()))));
        if (!c.serverRun()) {
            info.add(m.get(p, "land.buy.tax", Placeholder.unparsed("tax", plugin.accounts().format(Money.of(tax)))));
            info.add(m.get(p, c.paidUntil() > System.currentTimeMillis() ? "land.menu.paid" : "land.menu.unpaid",
                    Placeholder.unparsed("date", new SimpleDateFormat("MM/dd HH:mm").format(new Date(c.paidUntil())))));
        }
        info.add(m.get(p, "land.menu.you", Placeholder.unparsed("role", m.raw(m.language(p),
                "land.role." + key(c.role(p.getUniqueId()))))));
        menu.set(4, MarketMenu.button(Material.GRASS_BLOCK, Component.text(land.title(p, c)),
                info.toArray(Component[]::new)), null);

        menu.set(9, MarketMenu.button(Material.IRON_HELMET, m.get(p, "land.role.member"),
                m.get(p, "land.menu.member-hint")), null);
        menu.set(18, MarketMenu.button(Material.LEATHER_HELMET, m.get(p, "land.role.visitor"),
                m.get(p, "land.menu.visitor-hint")), null);
        Flag[] flags = Flag.values();
        for (int i = 0; i < flags.length; i++) {
            Flag f = flags[i];
            for (Role r : new Role[] {Role.MEMBER, Role.VISITOR}) {
                boolean on = c.flags().get(r).contains(f);
                int slot = (r == Role.MEMBER ? 10 : 19) + i;
                menu.set(slot, toggle(p, FLAG_ICONS.get(f), m.get(p, "land.flag." + key(f)),
                        m.get(p, "land.flag." + key(f) + ".hint"), on, manage), manage ? e -> {
                            Claim now = land.get(c.id());
                            if (still(p, now)) {
                                land.update(now.withFlag(r, f, !now.flags().get(r).contains(f)));
                                open(p, now);
                            }
                        } : null);
            }
        }
        menu.set(27, MarketMenu.button(Material.COMPASS, m.get(p, "land.menu.options"),
                m.get(p, "land.menu.options-hint")), null);
        Option[] options = Option.values();
        for (int i = 0; i < options.length; i++) {
            Option o = options[i];
            menu.set(28 + i, toggle(p, OPTION_ICONS.get(o), m.get(p, "land.option." + key(o)),
                    m.get(p, "land.option." + key(o) + ".hint"), c.has(o), manage), manage ? e -> {
                        Claim now = land.get(c.id());
                        if (still(p, now)) {
                            land.update(now.withOption(o, !now.has(o)));
                            open(p, now);
                        }
                    } : null);
        }

        menu.set(37, MarketMenu.button(Material.PLAYER_HEAD, m.get(p, "land.menu.people"),
                m.get(p, "land.menu.people-hint", Placeholder.unparsed("count", Integer.toString(c.people().size())))),
                e -> people(p, c));
        if (manage) {
            menu.set(39, MarketMenu.button(Material.NAME_TAG, m.get(p, "land.menu.rename")), e -> rename(p, c));
        }
        if (owner && !c.serverRun()) {
            menu.set(41, MarketMenu.button(Material.GOLD_INGOT, m.get(p, "land.menu.tax"),
                    m.get(p, "land.menu.tax-hint")), e -> prepayForm(p, c, tax));
        }
        menu.set(43, MarketMenu.button(Material.SPYGLASS, m.get(p, "land.menu.show")), e -> {
            p.closeInventory();
            land.show(p, 30);
        });
        menu.set(45, MarketMenu.button(Material.BOOK, m.get(p, "land.menu.list")), e -> list(p));
        if (owner) {
            menu.set(53, MarketMenu.button(Material.BARRIER, m.get(p, "land.menu.abandon")), e -> {
                p.closeInventory();
                land.abandon(p, c);
            });
        }
        p.openInventory(menu.getInventory());
    }

    /** Whether the player may still change this land: it can be sold, or their role taken, while a menu is open. */
    private boolean still(Player p, Claim now) {
        if (now != null && land.manages(p, now)) {
            return true;
        }
        p.closeInventory();
        m().send(p, now == null ? "land.changed" : "land.not-yours");
        return false;
    }

    private ItemStack toggle(Player p, Material icon, Component name, Component hint, boolean on, boolean manage) {
        ItemStack item = MarketMenu.button(icon, name, hint, m().get(p, on ? "land.menu.on" : "land.menu.off"),
                manage ? m().get(p, "land.menu.click-toggle") : Component.empty());
        item.editMeta(meta -> {
            meta.setEnchantmentGlintOverride(on);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        });
        return item;
    }

    // --- People ----------------------------------------------------------------------------------------------

    void people(Player p, Claim seen) {
        Claim c = land.get(seen.id());
        if (c == null) {
            return;
        }
        plugin.accounts().async(() -> {
            List<Account> known = new ArrayList<>();
            for (UUID id : c.people().keySet()) {
                plugin.accounts().store().account(id).ifPresent(known::add);
            }
            Bukkit.getScheduler().runTask(plugin, () -> drawPeople(p, c, known));
        }, () -> m().send(p, "error"));
    }

    private void drawPeople(Player p, Claim c, List<Account> known) {
        Messages m = m();
        boolean manage = land.manages(p, c);
        Menu menu = new Menu(6, m.get(p, "land.menu.people"));
        for (int i = 0; i < Math.min(45, known.size()); i++) {
            Account a = known.get(i);
            Role r = c.role(a.id());
            ItemStack head = MarketMenu.button(r == Role.BANNED ? Material.SKELETON_SKULL : Material.PLAYER_HEAD,
                    Component.text(a.name()), m.get(p, "land.role." + key(r)),
                    manage ? m.get(p, "land.menu.click-change") : Component.empty());
            menu.set(i, head, manage ? e -> roleForm(p, c, a.id(), a.name()) : null);
        }
        if (manage) {
            menu.set(49, MarketMenu.button(Material.EMERALD, m.get(p, "land.menu.add")), e -> addForm(p, c));
        }
        menu.set(45, MarketMenu.button(Material.ARROW, m.get(p, "menu.back")), e -> open(p, c));
        p.openInventory(menu.getInventory());
    }

    private void addForm(Player p, Claim c) {
        Messages m = m();
        p.closeInventory();
        plugin.dialogs().form(p, m.get(p, "land.menu.add"), null, List.of(), List.of(
                DialogInput.text("name", m.get(p, "land.menu.add-name")).maxLength(16).build(),
                roleInput(p, c, Role.MEMBER)), m.get(p, "land.menu.add"), m.get(p, "cancel"), r -> {
                    String name = r.getText("name");
                    Role role = Role.valueOf(String.valueOf(r.getText("role")).toUpperCase(Locale.ROOT));
                    setRoleByName(p, c, name == null ? "" : name.trim(), role);
                });
    }

    private void roleForm(Player p, Claim c, UUID who, String name) {
        Messages m = m();
        p.closeInventory();
        plugin.dialogs().form(p, Component.text(name), null, List.of(), List.of(roleInput(p, c, c.role(who))),
                m.get(p, "land.menu.save"), m.get(p, "cancel"), r -> {
                    Role role = Role.valueOf(String.valueOf(r.getText("role")).toUpperCase(Locale.ROOT));
                    apply(p, c, who, name, role);
                });
    }

    private DialogInput roleInput(Player p, Claim c, Role current) {
        Messages m = m();
        List<SingleOptionDialogInput.OptionEntry> options = new ArrayList<>();
        List<Role> roles = new ArrayList<>(List.of(Role.MEMBER, Role.BANNED, Role.VISITOR));
        if (p.getUniqueId().equals(c.owner()) || c.serverRun()) {
            roles.add(1, Role.MANAGER);
        }
        for (Role r : roles) {
            options.add(SingleOptionDialogInput.OptionEntry.create(key(r), m.get(p, r == Role.VISITOR
                    ? "land.menu.remove" : "land.role." + key(r)), r == current));
        }
        return DialogInput.singleOption("role", m.get(p, "land.menu.role"), options).build();
    }

    /** Looks a player up by name (they must have played here) and gives them a role. */
    void setRoleByName(Player p, Claim c, String name, Role role) {
        Messages m = m();
        plugin.accounts().async(() -> {
            var found = plugin.accounts().store().byName(name);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (found.isEmpty()) {
                    m.send(p, "player.unknown", Placeholder.unparsed("player", name));
                    return;
                }
                apply(p, c, found.get().id(), found.get().name(), role);
            });
        }, () -> m.send(p, "error"));
    }

    private void apply(Player p, Claim seen, UUID who, String name, Role role) {
        Messages m = m();
        Claim c = land.get(seen.id());
        if (c == null || !land.manages(p, c)) {
            m.send(p, "land.not-yours");
            return;
        }
        if (who.equals(c.owner())) {
            m.send(p, "land.owner-role");
            return;
        }
        if ((role == Role.MANAGER || c.role(who) == Role.MANAGER) && !p.getUniqueId().equals(c.owner())
                && !c.serverRun()) {
            m.send(p, "land.owner-only");
            return;
        }
        land.setRole(c, who, role);
        m.send(p, role == Role.VISITOR ? "land.role-removed" : "land.role-set", Placeholder.unparsed("player", name),
                Placeholder.unparsed("role", m.raw(m.language(p), "land.role." + key(role))));
        Player them = Bukkit.getPlayer(who);
        if (them != null && !them.equals(p) && role != Role.VISITOR) {
            m.send(them, "land.role-given", Placeholder.unparsed("land", land.title(them, c)),
                    Placeholder.unparsed("role", m.raw(m.language(them), "land.role." + key(role))));
        }
    }

    // --- Name and tax ----------------------------------------------------------------------------------------

    private void rename(Player p, Claim c) {
        Messages m = m();
        p.closeInventory();
        plugin.dialogs().form(p, m.get(p, "land.menu.rename"), null, List.of(), List.of(
                DialogInput.text("name", m.get(p, "land.menu.rename")).initial(c.name()).maxLength(32).build()),
                m.get(p, "land.menu.save"), m.get(p, "cancel"), r -> {
                    Claim now = land.get(c.id());
                    String name = r.getText("name");
                    if (now != null && land.manages(p, now)) {
                        land.update(now.withName(name == null ? "" : name.strip()));
                        m.send(p, "land.renamed");
                    }
                });
    }

    private void prepayForm(Player p, Claim c, long tax) {
        Messages m = m();
        p.closeInventory();
        plugin.dialogs().form(p, m.get(p, "land.menu.tax"), null, List.of(m.get(p, "land.buy.tax",
                Placeholder.unparsed("tax", plugin.accounts().format(Money.of(tax))))), List.of(
                DialogInput.numberRange("days", m.get(p, "land.menu.days"), 1, 30).step(1f).initial(7f)
                        .labelFormat("%s: %s").build()),
                m.get(p, "land.menu.pay"), m.get(p, "cancel"), r -> {
                    Float days = r.getFloat("days");
                    land.prepay(p, c, days == null ? 1 : Math.round(days));
                });
    }

    // --- All your land ---------------------------------------------------------------------------------------

    void list(Player p) {
        Messages m = m();
        plugin.accounts().async(() -> {
            List<Claim> mine = land.store().owned(p.getUniqueId());
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (mine.isEmpty()) {
                    m.send(p, "land.none", Placeholder.unparsed("tool", land.settings().tool().getKey().getKey()));
                    p.closeInventory();
                    return;
                }
                Menu menu = new Menu(6, m.get(p, "land.menu.list"));
                for (int i = 0; i < Math.min(54, mine.size()); i++) {
                    Claim c = mine.get(i);
                    boolean here = c.server().equals(plugin.serverName());
                    menu.set(i, MarketMenu.button(Material.GRASS_BLOCK, Component.text(land.title(p, c)),
                            m.get(p, "land.menu.where", Placeholder.unparsed("world", c.box().world()),
                                    Placeholder.unparsed("x1", Integer.toString(c.box().minX())),
                                    Placeholder.unparsed("z1", Integer.toString(c.box().minZ())),
                                    Placeholder.unparsed("x2", Integer.toString(c.box().maxX())),
                                    Placeholder.unparsed("z2", Integer.toString(c.box().maxZ()))),
                            here ? m.get(p, "land.menu.click-open") : m.get(p, "land.menu.elsewhere",
                                    Placeholder.unparsed("server", c.server()))),
                            here ? e -> open(p, c) : null);
                }
                p.openInventory(menu.getInventory());
            });
        }, () -> m.send(p, "error"));
    }
}
