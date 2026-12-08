package sh.aki.ballast.paper;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/** /trade player, /trade accept, /trade deny. */
final class TradeCommands {

    private final BallastPlugin plugin;
    private final Trades trades;

    TradeCommands(BallastPlugin plugin, Trades trades) {
        this.plugin = plugin;
        this.trades = trades;
    }

    void register(Commands commands) {
        commands.register(Commands.literal("trade")
                .requires(s -> s.getSender() instanceof Player && s.getSender().hasPermission("ballast.trade"))
                .then(Commands.literal("accept").executes(c -> {
                    trades.accept((Player) c.getSource().getSender(), null);
                    return Command.SINGLE_SUCCESS;
                }).then(Commands.argument("from", StringArgumentType.word()).executes(c -> {
                    trades.accept((Player) c.getSource().getSender(), StringArgumentType.getString(c, "from"));
                    return Command.SINGLE_SUCCESS;
                })))
                .then(Commands.literal("deny").executes(c -> {
                    trades.deny((Player) c.getSource().getSender());
                    return Command.SINGLE_SUCCESS;
                }))
                .then(Commands.argument("player", StringArgumentType.word()).suggests((c, b) -> {
                    String typed = b.getRemainingLowerCase();
                    for (Player p : Bukkit.getOnlinePlayers()) {
                        if (p.getName().toLowerCase(Locale.ROOT).startsWith(typed)) {
                            b.suggest(p.getName());
                        }
                    }
                    return b.buildFuture();
                }).executes(c -> {
                    Player from = (Player) c.getSource().getSender();
                    String name = StringArgumentType.getString(c, "player");
                    Player to = Bukkit.getPlayerExact(name);
                    if (to == null) {
                        plugin.messages().send(from, "trade.not-here", Placeholder.unparsed("player", name));
                    } else {
                        trades.request(from, to);
                    }
                    return Command.SINGLE_SUCCESS;
                }))
                .build(), "Trade with another player", List.of());
    }
}
