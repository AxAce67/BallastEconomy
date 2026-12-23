package sh.aki.ballast.paper;

import java.util.List;
import java.util.function.Consumer;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

/**
 * Small forms: confirm something, or fill in a few values. Answers come back on the main thread. Minecraft's own
 * dialogs where the server has them ({@code PaperDialogs}), a chest menu on older versions ({@link ChestForms}).
 */
final class Dialogs {

    /** Something to fill in. */
    sealed interface Input {
        String key();

        Component label();
    }

    /** A line of text. */
    record Text(String key, Component label, String initial, int maxLength) implements Input {
    }

    /** A whole number from {@code min} to {@code max}. */
    record Range(String key, Component label, int min, int max, int initial) implements Input {
    }

    /** One of a few; the answer is the option's id, as text. */
    record Choice(String key, Component label, List<Option> options) implements Input {
    }

    record Option(String id, Component label, boolean initial) {
    }

    /** Yes or no. */
    record Tick(String key, Component label, boolean initial) implements Input {
    }

    /** What the player filled in. Null for inputs the form did not have. */
    interface Answers {
        String text(String key);

        Integer number(String key);

        Boolean ticked(String key);
    }

    /** One form: what it says, what it asks for, and its two buttons. */
    record Form(Component title, ItemStack item, List<Component> lines, List<Input> inputs, Component yes,
            Component no, Consumer<Answers> onYes) {
    }

    /** Shows forms, in one way or another. */
    interface Screen {
        void show(Player player, Form form);
    }

    private final Screen screen;

    Dialogs(Plugin plugin, Messages messages) {
        this.screen = screen(plugin, messages);
    }

    private static Screen screen(Plugin plugin, Messages messages) {
        if (exists("io.papermc.paper.dialog.Dialog") && exists("io.papermc.paper.registry.data.dialog.type.DialogType")) {
            try {
                // By name, as it is compiled against a newer Paper than the rest.
                return (Screen) Class.forName("sh.aki.ballast.paper.PaperDialogs").getDeclaredConstructor(Plugin.class)
                        .newInstance(plugin);
            } catch (ReflectiveOperationException | LinkageError e) {
                plugin.getLogger().log(Level.WARNING, "Could not use dialogs; using menus instead", e);
            }
        }
        return new ChestForms(plugin, messages);
    }

    private static boolean exists(String type) {
        try {
            Class.forName(type, false, Dialogs.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    /** What has to hear events for the forms to work, or null. */
    Listener listener() {
        return screen instanceof Listener l ? l : null;
    }

    /** A yes/no question, with an item shown above the lines when given. */
    void confirm(Player player, Component title, ItemStack item, List<Component> lines, Component yes, Component no,
            Runnable onYes) {
        screen.show(player, new Form(title, item, lines, List.of(), yes, no, r -> onYes.run()));
    }

    /** A form: the given inputs, a confirm button and a cancel button. */
    void form(Player player, Component title, ItemStack item, List<Component> lines, List<Input> inputs,
            Component yes, Component no, Consumer<Answers> onYes) {
        screen.show(player, new Form(title, item, lines, inputs, yes, no, onYes));
    }
}
