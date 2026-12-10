package sh.aki.ballast.paper;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/** A chest screen of buttons. Items in it can never be taken or put in. */
final class Menu implements InventoryHolder {

    private final Inventory inventory;
    private final Map<Integer, Consumer<InventoryClickEvent>> actions = new HashMap<>();
    private Consumer<InventoryClickEvent> bottom;
    private Runnable onClose;

    Menu(int rows, Component title) {
        this.inventory = Bukkit.createInventory(this, rows * 9, title);
    }

    void set(int slot, ItemStack item, Consumer<InventoryClickEvent> action) {
        inventory.setItem(slot, item);
        if (action != null) {
            actions.put(slot, action);
        } else {
            actions.remove(slot);
        }
    }

    /** Runs for clicks in the player's own inventory below the menu (still cancelled). */
    void onBottomClick(Consumer<InventoryClickEvent> action) {
        this.bottom = action;
    }

    /** Runs when the player closes the menu (or it is closed for them). */
    void onClose(Runnable action) {
        this.onClose = action;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    /** Stops every click and drag in menus, and runs the button that was clicked. */
    static final class Clicks implements Listener {

        @EventHandler
        void onClick(InventoryClickEvent event) {
            if (!(event.getView().getTopInventory().getHolder(false) instanceof Menu menu)) {
                return;
            }
            event.setCancelled(true);
            if (event.getClickedInventory() == menu.inventory) {
                Consumer<InventoryClickEvent> action = menu.actions.get(event.getSlot());
                if (action != null) {
                    action.accept(event);
                }
            } else if (event.getClickedInventory() != null && menu.bottom != null) {
                menu.bottom.accept(event);
            }
        }

        @EventHandler
        void onClose(InventoryCloseEvent event) {
            if (event.getInventory().getHolder(false) instanceof Menu menu && menu.onClose != null) {
                menu.onClose.run();
            }
        }

        @EventHandler
        void onDrag(InventoryDragEvent event) {
            if (event.getView().getTopInventory().getHolder(false) instanceof Menu) {
                event.setCancelled(true);
            }
        }
    }
}
