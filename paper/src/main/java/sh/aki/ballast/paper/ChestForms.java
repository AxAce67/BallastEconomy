package sh.aki.ballast.paper;

import io.papermc.paper.event.player.AsyncChatEvent;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

/**
 * Forms as a chest menu, for Minecraft versions without dialogs. Each input has a row; text, and numbers too far away
 * to click to, are typed in the chat, which then doesn't go to anyone else.
 */
final class ChestForms implements Dialogs.Screen, Listener {

    private static final int MIDDLE = 4;
    private static final long TYPING_TICKS = 60 * 20;

    private final BallastPlugin plugin;
    /** What each player is typing. Chat is read off the main thread. */
    private final Map<UUID, Typing> typing = new ConcurrentHashMap<>();

    ChestForms(BallastPlugin plugin) {
        this.plugin = plugin;
    }

    /** Asked for each time: /ballast reload reads them again. */
    private Messages m() {
        return plugin.messages();
    }

    /** @param done takes what was typed, or null when the player thought better of it; on the main thread */
    private record Typing(Consumer<String> done) {
    }

    @Override
    public void show(Player player, Dialogs.Form form) {
        typing.remove(player.getUniqueId());
        // Only one thing to type and nothing to read first, such as a search: no menu needed.
        if (form.item() == null && form.lines().isEmpty() && form.inputs().size() == 1
                && form.inputs().get(0) instanceof Dialogs.Text t && t.initial().isEmpty()) {
            Open open = new Open(player, form);
            type(player, t.label(), typed -> {
                if (typed != null) {
                    open.values.put(t.key(), cut(typed, t.maxLength()));
                    form.onYes().accept(open);
                }
            });
            return;
        }
        new Open(player, form).open();
    }

    private void type(Player player, Component label, Consumer<String> done) {
        Typing mine = new Typing(done);
        typing.put(player.getUniqueId(), mine);
        player.closeInventory();
        m().send(player, "form.type", Placeholder.component("what", label));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (typing.remove(player.getUniqueId(), mine)) {
                m().send(player, "form.too-late");
            }
        }, TYPING_TICKS);
    }

    /** Before chat plugins, which would show it to everyone. */
    @EventHandler(priority = EventPriority.LOWEST)
    void onChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        Typing t = typing.remove(player.getUniqueId());
        if (t == null) {
            return;
        }
        event.setCancelled(true);
        // Full-width digits, as Japanese keyboards type them, are digits too.
        String text = Normalizer.normalize(PlainTextComponentSerializer.plainText().serialize(event.originalMessage()),
                Normalizer.Form.NFKC).strip();
        boolean stop = text.isEmpty() || text.equalsIgnoreCase("cancel") || text.equals("やめる");
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                t.done().accept(stop ? null : text);
            }
        });
    }

    /** A command is something else to do: what is said after it is chat again. */
    @EventHandler
    void onCommand(PlayerCommandPreprocessEvent event) {
        typing.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    void onQuit(PlayerQuitEvent event) {
        typing.remove(event.getPlayer().getUniqueId());
    }

    private static String cut(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max);
    }

    /** One form in front of a player, with what they filled in so far. */
    private final class Open implements Dialogs.Answers {
        private final Player player;
        private final Dialogs.Form form;
        private final Map<String, Object> values = new HashMap<>();
        private Menu menu;
        private boolean done;

        Open(Player player, Dialogs.Form form) {
            this.player = player;
            this.form = form;
            for (Dialogs.Input input : form.inputs()) {
                values.put(input.key(), switch (input) {
                    case Dialogs.Text t -> t.initial();
                    case Dialogs.Range r -> r.initial();
                    case Dialogs.Choice c -> c.options().stream().filter(Dialogs.Option::initial).findFirst()
                            .orElse(c.options().get(0)).id();
                    case Dialogs.Tick t -> t.initial();
                });
            }
        }

        void open() {
            int rows = form.inputs().size() + 2;
            menu = new Menu(rows, form.title());
            menu.set(MIDDLE, header(), null);
            for (int i = 0; i < form.inputs().size(); i++) {
                draw(form.inputs().get(i), (i + 1) * 9);
            }
            int last = (rows - 1) * 9;
            menu.set(last + 2, MarketMenu.button(Material.LIME_CONCRETE, form.yes(),
                    Wrap.lines(form.lines()).toArray(Component[]::new)), e -> {
                        if (!done) { // a second click can be on its way already
                            done = true;
                            player.closeInventory();
                            form.onYes().accept(this);
                        }
                    });
            menu.set(last + 6, MarketMenu.button(Material.RED_CONCRETE, form.no()), e -> player.closeInventory());
            player.openInventory(menu.getInventory());
        }

        private ItemStack header() {
            if (form.item() == null) {
                return MarketMenu.button(Material.PAPER, form.title(), Wrap.lines(form.lines()).toArray(Component[]::new));
            }
            ItemStack item = form.item().clone();
            item.editMeta(meta -> {
                List<Component> lore = meta.hasLore() ? new ArrayList<>(meta.lore()) : new ArrayList<>();
                Wrap.lines(form.lines()).forEach(line -> lore.add(MarketMenu.plain(line)));
                meta.lore(lore);
            });
            return item;
        }

        private void draw(Dialogs.Input input, int row) {
            switch (input) {
                case Dialogs.Text t -> menu.set(row + MIDDLE, MarketMenu.button(Material.NAME_TAG,
                        value(t, Component.text(text(t.key()))), m().get(player, "form.click-type")),
                        e -> type(player, t.label(), typed -> {
                            if (typed != null) {
                                values.put(t.key(), cut(typed, t.maxLength()));
                            }
                            open();
                        }));
                case Dialogs.Range r -> drawRange(r, row);
                case Dialogs.Choice c -> {
                    int at = row + MIDDLE - c.options().size() / 2;
                    for (Dialogs.Option o : c.options()) {
                        boolean on = o.id().equals(values.get(c.key()));
                        menu.set(at++, MarketMenu.button(on ? Material.LIME_DYE : Material.GRAY_DYE, o.label(),
                                c.label()), pick(c, row, o.id()));
                    }
                }
                case Dialogs.Tick t -> {
                    boolean on = ticked(t.key());
                    menu.set(row + MIDDLE, MarketMenu.button(on ? Material.LIME_DYE : Material.GRAY_DYE, t.label(),
                            m().get(player, on ? "land.menu.on" : "land.menu.off")), pick(t, row, !on));
                }
            }
        }

        private void drawRange(Dialogs.Range r, int row) {
            int now = number(r.key());
            step(r, row, 1, Component.text(r.min()), r.min(), now);
            step(r, row, 2, Component.text("-10"), now - 10, now);
            step(r, row, 3, Component.text("-1"), now - 1, now);
            ItemStack value = MarketMenu.button(Material.NAME_TAG, value(r, Component.text(now)),
                    m().get(player, "form.click-type"));
            menu.set(row + MIDDLE, value, e -> type(player, r.label(), typed -> {
                if (typed != null) {
                    long number = Market.parseMoney(typed);
                    if (number < 0) {
                        m().send(player, "form.not-a-number");
                    } else {
                        values.put(r.key(), (int) Math.clamp(number, (long) r.min(), (long) r.max()));
                    }
                }
                open();
            }));
            step(r, row, 5, Component.text("+1"), now + 1, now);
            step(r, row, 6, Component.text("+10"), now + 10, now);
            step(r, row, 7, Component.text(r.max()), r.max(), now);
        }

        /** A button to another number, or an empty place when that is where the player is already. */
        private void step(Dialogs.Range r, int row, int column, Component label, int to, int now) {
            int next = Math.clamp(to, r.min(), r.max());
            if (next == now) {
                menu.set(row + column, null, null);
                return;
            }
            menu.set(row + column, MarketMenu.button(next < now ? Material.RED_STAINED_GLASS_PANE
                    : Material.LIME_STAINED_GLASS_PANE, label), pick(r, row, next));
        }

        private Consumer<InventoryClickEvent> pick(Dialogs.Input input, int row, Object value) {
            return e -> {
                values.put(input.key(), value);
                draw(input, row);
            };
        }

        private Component value(Dialogs.Input input, Component value) {
            return Component.text().append(input.label(), Component.text(": "), value).build();
        }

        @Override
        public String text(String key) {
            return (String) values.get(key);
        }

        @Override
        public Integer number(String key) {
            return (Integer) values.get(key);
        }

        @Override
        public Boolean ticked(String key) {
            return (Boolean) values.get(key);
        }
    }
}
