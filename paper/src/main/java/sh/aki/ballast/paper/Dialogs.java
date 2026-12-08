package sh.aki.ballast.paper;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

/** Small dialogs: confirm something, or type in a value. Answers come back on the main thread. */
final class Dialogs {

    private static final ClickCallback.Options ONCE = ClickCallback.Options.builder().uses(1)
            .lifetime(Duration.ofMinutes(5)).build();

    private final Plugin plugin;

    Dialogs(Plugin plugin) {
        this.plugin = plugin;
    }

    /** A yes/no question, with an item shown above the lines when given. */
    void confirm(Player player, Component title, ItemStack item, List<Component> lines, Component yes, Component no,
            Runnable onYes) {
        Dialog dialog = Dialog.create(b -> b.empty()
                .base(DialogBase.builder(title).body(body(item, lines)).build())
                .type(DialogType.confirmation(
                        ActionButton.builder(yes).action(callback(r -> onYes.run())).build(),
                        ActionButton.builder(no).build())));
        player.showDialog(dialog);
    }

    /** A form: the given inputs, a confirm button and a cancel button. */
    void form(Player player, Component title, ItemStack item, List<Component> lines, List<DialogInput> inputs,
            Component yes, Component no, Consumer<DialogResponseView> onYes) {
        Dialog dialog = Dialog.create(b -> b.empty()
                .base(DialogBase.builder(title).body(body(item, lines)).inputs(inputs).build())
                .type(DialogType.confirmation(
                        ActionButton.builder(yes).action(callback(onYes)).build(),
                        ActionButton.builder(no).build())));
        player.showDialog(dialog);
    }

    private DialogAction callback(Consumer<DialogResponseView> then) {
        return DialogAction.customClick((response, audience) -> {
            if (Bukkit.isPrimaryThread()) {
                then.accept(response);
            } else {
                Bukkit.getScheduler().runTask(plugin, () -> then.accept(response));
            }
        }, ONCE);
    }

    private static List<DialogBody> body(ItemStack item, List<Component> lines) {
        List<DialogBody> body = new ArrayList<>();
        if (item != null) {
            body.add(DialogBody.item(item).showTooltip(true).showDecorations(true).build());
        }
        for (Component line : lines) {
            body.add(DialogBody.plainMessage(line));
        }
        return body;
    }
}
