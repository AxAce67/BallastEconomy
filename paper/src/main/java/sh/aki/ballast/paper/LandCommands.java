package sh.aki.ballast.paper;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import sh.aki.ballast.core.land.Claim;
import sh.aki.ballast.core.land.Plot;
import sh.aki.ballast.core.land.Role;

/** /land and its parts. Most of it is also in the menu. */
final class LandCommands {

    private final BallastPlugin plugin;
    private final Land land;
    private final LandMenu menu;
    private final LandDeals deals;

    LandCommands(BallastPlugin plugin, Land land) {
        this.plugin = plugin;
        this.land = land;
        this.menu = new LandMenu(plugin, land);
        this.deals = new LandDeals(plugin, land);
    }

    void register(Commands commands) {
        commands.register(Commands.literal("land")
                .requires(s -> s.getSender().hasPermission("ballast.land"))
                .executes(c -> player(c, this::main))
                .then(Commands.literal("pos1").executes(c -> player(c, p -> land.pick(p, p.getLocation().getBlock(),
                        true, false))))
                .then(Commands.literal("pos2").executes(c -> player(c, p -> land.pick(p, p.getLocation().getBlock(),
                        false, false))))
                .then(Commands.literal("claim").executes(c -> player(c, p -> land.buy(p, false))))
                .then(Commands.literal("info").executes(c -> player(c, p -> here(p, cl -> menu.open(p, cl)))))
                .then(Commands.literal("list").executes(c -> player(c, menu::list)))
                .then(Commands.literal("show").executes(c -> player(c, p -> {
                    land.show(p, 30);
                    plugin.messages().send(p, "land.showing");
                })))
                .then(Commands.literal("abandon").executes(c -> player(c, p -> owned(p, cl -> land.abandon(p, cl)))))
                .then(Commands.literal("tax").then(Commands.argument("days", IntegerArgumentType.integer(1, 30))
                        .executes(c -> player(c, p -> owned(p, cl -> land.prepay(p, cl,
                                IntegerArgumentType.getInteger(c, "days")))))))
                .then(Commands.literal("sell")
                        .then(Commands.literal("cancel").executes(c -> player(c, p -> owned(p, cl -> deals.unsell(p, cl)))))
                        .then(Commands.argument("price", LongArgumentType.longArg(1))
                                .executes(c -> player(c, p -> owned(p, cl -> deals.sell(p, cl,
                                        LongArgumentType.getLong(c, "price")))))))
                .then(Commands.literal("market").executes(c -> player(c, deals::market)))
                .then(Commands.literal("buy")
                        .executes(c -> player(c, p -> here(p, cl -> deals.buy(p, cl.id()))))
                        .then(Commands.argument("id", LongArgumentType.longArg(1))
                                .executes(c -> player(c, p -> deals.buy(p, LongArgumentType.getLong(c, "id"))))))
                .then(Commands.literal("plot")
                        .executes(c -> player(c, deals::list))
                        .then(Commands.literal("create").then(Commands.argument("rent", LongArgumentType.longArg(0))
                                .executes(c -> player(c, p -> owned(p, cl -> deals.createPlot(p, cl,
                                        LongArgumentType.getLong(c, "rent"), ""))))
                                .then(Commands.argument("name", StringArgumentType.greedyString())
                                        .executes(c -> player(c, p -> owned(p, cl -> deals.createPlot(p, cl,
                                                LongArgumentType.getLong(c, "rent"),
                                                StringArgumentType.getString(c, "name"))))))))
                        .then(Commands.literal("delete").executes(c -> player(c, p -> owned(p, cl -> inPlot(p,
                                pl -> deals.deletePlot(p, pl))))))
                        .then(Commands.literal("leave").executes(c -> player(c, p -> inPlot(p, pl -> deals.leave(p, pl))))))
                .then(Commands.literal("rent")
                        .executes(c -> player(c, p -> inPlot(p, pl -> deals.rent(p, pl, 1))))
                        .then(Commands.argument("days", IntegerArgumentType.integer(1, 365))
                                .executes(c -> player(c, p -> inPlot(p, pl -> deals.rent(p, pl,
                                        IntegerArgumentType.getInteger(c, "days")))))))
                .then(role("trust", Role.MEMBER))
                .then(role("manager", Role.MANAGER))
                .then(role("untrust", Role.VISITOR))
                .then(role("ban", Role.BANNED))
                .then(role("unban", Role.VISITOR))
                .then(Commands.literal("admin").requires(s -> s.getSender().hasPermission("ballast.land.admin"))
                        .executes(c -> player(c, p -> land.buy(p, true))))
                .then(Commands.literal("collect").requires(s -> s.getSender().hasPermission("ballast.land.admin"))
                        .executes(c -> {
                            CommandSender s = c.getSource().getSender();
                            plugin.accounts().async(() -> {
                                land.collect();
                                plugin.messages().send(s, "land.tax.collected");
                            }, () -> plugin.messages().send(s, "error"));
                            return Command.SINGLE_SUCCESS;
                        }))
                .then(Commands.literal("bypass").requires(s -> s.getSender().hasPermission("ballast.land.admin"))
                        .executes(c -> player(c, p -> plugin.messages().send(p, land.toggleBypass(p)
                                ? "land.bypass.on" : "land.bypass.off"))))
                .build(), "Land protection", List.of("claim"));
    }

    private LiteralCommandNode<CommandSourceStack> role(String name, Role role) {
        RequiredArgumentBuilder<CommandSourceStack, String> arg = Commands.argument("player",
                StringArgumentType.word()).suggests((c, b) -> {
                    String typed = b.getRemainingLowerCase();
                    for (Player p : Bukkit.getOnlinePlayers()) {
                        if (p.getName().toLowerCase(Locale.ROOT).startsWith(typed)) {
                            b.suggest(p.getName());
                        }
                    }
                    return b.buildFuture();
                });
        return Commands.literal(name).then(arg.executes(c -> player(c, p -> managed(p, cl -> menu.setRoleByName(p,
                cl, StringArgumentType.getString(c, "player"), role))))).build();
    }

    /** /land alone: the menu of the land you stand on, or your list, or how to start. */
    private void main(Player p) {
        Claim c = land.at(p.getLocation());
        if (c != null) {
            menu.open(p, c);
        } else {
            menu.list(p);
        }
    }

    private void here(Player p, Consumer<Claim> then) {
        Claim c = land.at(p.getLocation());
        if (c == null) {
            plugin.messages().send(p, "land.not-here");
        } else {
            then.accept(c);
        }
    }

    private void inPlot(Player p, Consumer<Plot> then) {
        Plot pl = deals.plotAt(p.getLocation());
        if (pl == null) {
            plugin.messages().send(p, "plot.not-here");
        } else {
            then.accept(pl);
        }
    }

    private void managed(Player p, Consumer<Claim> then) {
        here(p, c -> {
            if (land.manages(p, c)) {
                then.accept(c);
            } else {
                plugin.messages().send(p, "land.not-yours");
            }
        });
    }

    private void owned(Player p, Consumer<Claim> then) {
        here(p, c -> {
            if (p.getUniqueId().equals(c.owner()) || c.serverRun() && land.manages(p, c)) {
                then.accept(c);
            } else {
                plugin.messages().send(p, "land.owner-only");
            }
        });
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
