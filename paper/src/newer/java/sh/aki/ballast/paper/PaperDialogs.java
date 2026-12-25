package sh.aki.ballast.paper;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/** Forms as Minecraft's own dialogs. Only {@link Dialogs} makes it, on servers that have them. */
final class PaperDialogs implements Dialogs.Screen {

    private static final ClickCallback.Options ONCE = ClickCallback.Options.builder().uses(1)
            .lifetime(Duration.ofMinutes(5)).build();

    private final Plugin plugin;

    PaperDialogs(Plugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void show(Player player, Dialogs.Form form) {
        List<DialogBody> body = new ArrayList<>();
        if (form.item() != null) {
            body.add(DialogBody.item(form.item()).showTooltip(true).showDecorations(true).build());
        }
        for (Component line : form.lines()) {
            body.add(DialogBody.plainMessage(line));
        }
        Dialog dialog = Dialog.create(b -> b.empty()
                .base(DialogBase.builder(form.title()).body(body)
                        .inputs(form.inputs().stream().map(PaperDialogs::input).toList()).build())
                .type(DialogType.confirmation(
                        ActionButton.builder(form.yes()).action(callback(form)).build(),
                        ActionButton.builder(form.no()).build())));
        player.showDialog(dialog);
    }

    private static DialogInput input(Dialogs.Input input) {
        return switch (input) {
            case Dialogs.Text t -> DialogInput.text(t.key(), t.label()).initial(t.initial()).maxLength(t.maxLength())
                    .build();
            case Dialogs.Range r -> DialogInput.numberRange(r.key(), r.label(), r.min(), r.max()).step(1f)
                    .initial((float) r.initial()).labelFormat("%s: %s").build();
            case Dialogs.Choice c -> DialogInput.singleOption(c.key(), c.label(), c.options().stream()
                    .map(o -> SingleOptionDialogInput.OptionEntry.create(o.id(), o.label(), o.initial())).toList())
                    .build();
            case Dialogs.Tick t -> DialogInput.bool(t.key(), t.label()).initial(t.initial()).build();
        };
    }

    private DialogAction callback(Dialogs.Form form) {
        return DialogAction.customClick((response, audience) -> {
            Dialogs.Answers answers = answers(form, response);
            if (Bukkit.isPrimaryThread()) {
                form.onYes().accept(answers);
            } else {
                Bukkit.getScheduler().runTask(plugin, () -> form.onYes().accept(answers));
            }
        }, ONCE);
    }

    /** A changed game can send anything: answers are held to what the form allows. */
    private static Dialogs.Answers answers(Dialogs.Form form, DialogResponseView r) {
        return new Dialogs.Answers() {
            @Override
            public String text(String key) {
                String value = r.getText(key);
                for (Dialogs.Input input : form.inputs()) {
                    if (input instanceof Dialogs.Text t && t.key().equals(key) && value != null && value.length() > t.maxLength()) {
                        return value.substring(0, t.maxLength());
                    }
                }
                return value;
            }

            @Override
            public Integer number(String key) {
                Float value = r.getFloat(key);
                if (value == null) {
                    return null;
                }
                int number = Math.round(value);
                for (Dialogs.Input input : form.inputs()) {
                    if (input instanceof Dialogs.Range range && range.key().equals(key)) {
                        return Math.clamp(number, range.min(), range.max());
                    }
                }
                return number;
            }

            @Override
            public Boolean ticked(String key) {
                return r.getBoolean(key);
            }
        };
    }
}
