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

/** /ah (the market) and /mail. */
final class MarketCommands {

    private final BallastPlugin plugin;

    MarketCommands(BallastPlugin plugin) {
        this.plugin = plugin;
    }

    void register(Commands commands) {
        commands.register(Commands.literal("ah")
                .requires(s -> s.getSender().hasPermission("ballast.market"))
                .executes(c -> player(c, p -> new MarketMenu(plugin).browse(p, MarketMenu.View.FIRST)))
                .then(Commands.literal("sell")
                        .executes(c -> player(c, p -> plugin.market().sell(p)))
                        .then(Commands.argument("price", LongArgumentType.longArg(1))
                                .executes(c -> player(c, p -> sell(p, LongArgumentType.getLong(c, "price"), -1)))
                                .then(Commands.argument("amount", IntegerArgumentType.integer(1, 64000))
                                        .executes(c -> player(c, p -> sell(p, LongArgumentType.getLong(c, "price"),
                                                IntegerArgumentType.getInteger(c, "amount")))))))
                .then(Commands.literal("price").executes(c -> player(c, p -> {
                    org.bukkit.inventory.ItemStack hand = p.getInventory().getItemInMainHand();
                    if (hand.getType().isAir()) {
                        plugin.messages().send(p, "market.hold-item");
                    } else {
                        new PriceMenu(plugin).open(p, hand, false);
                    }
                })))
                .then(Commands.literal("mine").executes(c -> player(c, p -> new MarketMenu(plugin).mine(p))))
                .build(), "The market", List.of("market"));

        commands.register(Commands.literal("mail")
                .requires(s -> s.getSender().hasPermission("ballast.market"))
                .executes(c -> player(c, p -> new MarketMenu(plugin).mailbox(p)))
                .build(), "Your mailbox", List.of("mailbox"));
    }

    private void sell(Player p, long price, int amount) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) {
            plugin.messages().send(p, "market.hold-item");
            return;
        }
        plugin.market().list(p, hand.clone(), amount < 0 ? hand.getAmount() : amount, price);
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
