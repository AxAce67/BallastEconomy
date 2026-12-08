package sh.aki.ballast.paper;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** /auction [start [price [hours]] | mine | bid id amount]. */
final class AuctionCommands {

    private final BallastPlugin plugin;
    private final Auctions auctions;

    AuctionCommands(BallastPlugin plugin, Auctions auctions) {
        this.plugin = plugin;
        this.auctions = auctions;
    }

    void register(Commands commands) {
        commands.register(Commands.literal("auction")
                .requires(s -> s.getSender().hasPermission("ballast.market"))
                .executes(c -> player(c, p -> auctions.menu(p, 0, false)))
                .then(Commands.literal("mine").executes(c -> player(c, p -> auctions.menu(p, 0, true))))
                .then(Commands.literal("start")
                        .executes(c -> player(c, auctions::startForm))
                        .then(Commands.argument("price", LongArgumentType.longArg(1))
                                .executes(c -> player(c, p -> start(p, LongArgumentType.getLong(c, "price"), -1)))
                                .then(Commands.argument("hours", IntegerArgumentType.integer(1, 720))
                                        .executes(c -> player(c, p -> start(p, LongArgumentType.getLong(c, "price"),
                                                IntegerArgumentType.getInteger(c, "hours")))))))
                .then(Commands.literal("bid").then(Commands.argument("id", LongArgumentType.longArg(1))
                        .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                .executes(c -> player(c, p -> auctions.bid(p, LongArgumentType.getLong(c, "id"),
                                        LongArgumentType.getLong(c, "amount")))))))
                .build(), "Auctions", List.of("auctions"));
    }

    private void start(Player p, long price, int hours) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) {
            plugin.messages().send(p, "market.hold-item");
            return;
        }
        auctions.start(p, hand.clone(), hand.getAmount(), price, hours < 0 ? auctions.defaultHours() : hours);
    }

    private int player(CommandContext<CommandSourceStack> c, Consumer<Player> action) {
        if (c.getSource().getSender() instanceof Player p) {
            action.accept(p);
        } else {
            plugin.messages().send(c.getSource().getSender(), "players-only");
        }
        return Command.SINGLE_SUCCESS;
    }
}
