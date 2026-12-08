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

/** /orders [place [unit price [quantity]] | mine]. */
final class OrderCommands {

    private final BallastPlugin plugin;
    private final Orders orders;

    OrderCommands(BallastPlugin plugin, Orders orders) {
        this.plugin = plugin;
        this.orders = orders;
    }

    void register(Commands commands) {
        commands.register(Commands.literal("orders")
                .requires(s -> s.getSender().hasPermission("ballast.market"))
                .executes(c -> player(c, p -> orders.menu(p, 0, null, false)))
                .then(Commands.literal("mine").executes(c -> player(c, p -> orders.menu(p, 0, null, true))))
                .then(Commands.literal("place")
                        .executes(c -> player(c, orders::placeForm))
                        .then(Commands.argument("price", LongArgumentType.longArg(1))
                                .then(Commands.argument("quantity", IntegerArgumentType.integer(1, 100_000))
                                        .executes(c -> player(c, p -> place(p, LongArgumentType.getLong(c, "price"),
                                                IntegerArgumentType.getInteger(c, "quantity")))))))
                .build(), "Buy orders", List.of("order", "buyorders"));
    }

    private void place(Player p, long price, int quantity) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) {
            plugin.messages().send(p, "market.hold-item");
            return;
        }
        orders.place(p, hand, quantity, price);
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
