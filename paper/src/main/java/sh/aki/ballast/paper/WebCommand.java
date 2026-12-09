package sh.aki.ballast.paper;

import com.mojang.brigadier.Command;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;

/** /web: a one-time link that signs you in to the web pages. /web logout signs you out everywhere. */
final class WebCommand {

    private final BallastPlugin plugin;

    WebCommand(BallastPlugin plugin) {
        this.plugin = plugin;
    }

    void register(Commands commands) {
        commands.register(Commands.literal("web")
                .requires(s -> s.getSender().hasPermission("ballast.web"))
                .executes(c -> {
                    if (c.getSource().getSender() instanceof Player p) {
                        link(p);
                    } else {
                        plugin.messages().send(c.getSource().getSender(), "players-only");
                    }
                    return Command.SINGLE_SUCCESS;
                })
                .then(Commands.literal("logout").executes(c -> {
                    if (c.getSource().getSender() instanceof Player p) {
                        plugin.accounts().async(() -> {
                            int n = plugin.webStore().endAll(p.getUniqueId());
                            plugin.messages().send(p, "web.signed-out", Placeholder.unparsed("count", Integer.toString(n)));
                        }, () -> plugin.messages().send(p, "error"));
                    }
                    return Command.SINGLE_SUCCESS;
                }))
                .build(), "Sign in to the web pages", List.of());
    }

    private void link(Player p) {
        String url = plugin.getConfig().getString("web.url", "").trim();
        if (url.isEmpty()) {
            plugin.messages().send(p, "web.off");
            return;
        }
        String base = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        boolean admin = p.hasPermission("ballast.admin");
        plugin.accounts().async(() -> {
            String token = plugin.webStore().issue(p.getUniqueId(), admin,
                    p.hasPermission("ballast.market"), Web.TOKEN_MILLIS);
            plugin.messages().send(p, "web.link", Placeholder.styling("open",
                    ClickEvent.openUrl(base + "/login?t=" + token)));
        }, () -> plugin.messages().send(p, "error"));
    }
}
