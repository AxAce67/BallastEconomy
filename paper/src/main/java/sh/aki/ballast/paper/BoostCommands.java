package sh.aki.ballast.paper;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.text.SimpleDateFormat;
import java.util.Date;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;
import sh.aki.ballast.core.jobs.Boost;

/** /ballast boost: pay events for every job or one. */
final class BoostCommands {

    private final BallastPlugin plugin;

    BoostCommands(BallastPlugin plugin) {
        this.plugin = plugin;
    }

    LiteralArgumentBuilder<CommandSourceStack> node() {
        return Commands.literal("boost")
                .executes(c -> list(c.getSource().getSender()))
                .then(Commands.literal("stop").executes(c -> {
                    CommandSender s = c.getSource().getSender();
                    Boosts b = plugin.boosts();
                    if (b == null) {
                        return off(s);
                    }
                    plugin.accounts().async(() -> {
                        int n = b.store().stop(System.currentTimeMillis());
                        b.reload();
                        plugin.signals().send(Signals.BOOSTS);
                        plugin.messages().send(s, "boost.stopped", Placeholder.unparsed("count", Integer.toString(n)));
                    }, () -> plugin.messages().send(s, "error"));
                    return Command.SINGLE_SUCCESS;
                }))
                .then(Commands.argument("multiplier", DoubleArgumentType.doubleArg(0.1, 10))
                        .then(Commands.argument("minutes", IntegerArgumentType.integer(1, 60 * 24 * 14))
                                .executes(c -> start(c, null))
                                .then(Commands.argument("job", StringArgumentType.word())
                                        .suggests((c, b) -> {
                                            if (plugin.jobs() != null) {
                                                plugin.jobs().jobs().forEach(j -> b.suggest(j.id()));
                                            }
                                            return b.buildFuture();
                                        })
                                        .executes(c -> start(c, StringArgumentType.getString(c, "job"))))));
    }

    private int start(CommandContext<CommandSourceStack> c, String job) {
        CommandSender s = c.getSource().getSender();
        Boosts b = plugin.boosts();
        if (b == null) {
            return off(s);
        }
        if (job != null && plugin.jobs().job(job).isEmpty()) {
            plugin.messages().send(s, "jobs.unknown", Placeholder.unparsed("job", job));
            return Command.SINGLE_SUCCESS;
        }
        double x = DoubleArgumentType.getDouble(c, "multiplier");
        int minutes = IntegerArgumentType.getInteger(c, "minutes");
        long now = System.currentTimeMillis();
        plugin.accounts().async(() -> {
            b.store().start(job, x, now, now + minutes * 60_000L, "by " + s.getName());
            b.reload();
            plugin.signals().send(Signals.BOOSTS);
            Discord d = plugin.discord();
            if (d != null) {
                String lang = d.settings().language();
                d.boost(job == null ? plugin.messages().raw(lang, "discord.all-jobs")
                        : plugin.jobs().job(job).map(j -> j.name(lang)).orElse(job), x, minutes);
            }
            plugin.messages().send(s, "boost.set", Placeholder.unparsed("times", Boosts.times(x)),
                    Placeholder.unparsed("minutes", Integer.toString(minutes)));
        }, () -> plugin.messages().send(s, "error"));
        return Command.SINGLE_SUCCESS;
    }

    private int list(CommandSender s) {
        Boosts b = plugin.boosts();
        if (b == null) {
            return off(s);
        }
        long now = System.currentTimeMillis();
        SimpleDateFormat f = new SimpleDateFormat("MM/dd HH:mm");
        if (b.current().isEmpty()) {
            plugin.messages().send(s, "boost.none");
        }
        for (Boost x : b.current()) {
            plugin.messages().send(s, x.active(now) ? "boost.line" : "boost.line-later",
                    Placeholder.unparsed("what", b.what(s, x)), Placeholder.unparsed("times", Boosts.times(x.multiplier())),
                    Placeholder.unparsed("from", f.format(new Date(x.starts()))),
                    Placeholder.unparsed("until", f.format(new Date(x.ends()))));
        }
        return Command.SINGLE_SUCCESS;
    }

    private int off(CommandSender s) {
        plugin.messages().send(s, "boost.off");
        return Command.SINGLE_SUCCESS;
    }
}
