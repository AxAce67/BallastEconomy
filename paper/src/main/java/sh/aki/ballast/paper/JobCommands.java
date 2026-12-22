package sh.aki.ballast.paper;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import sh.aki.ballast.core.Account;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.jobs.Job;
import sh.aki.ballast.core.jobs.JobStats;

/** /jobs: the menu, joining and leaving, rankings, and (for admins) how each job pays against the target. */
final class JobCommands {

    /** Within this share of the target, a job counts as on target. */
    private static final double CLOSE = 0.15;

    private final BallastPlugin plugin;

    JobCommands(BallastPlugin plugin) {
        this.plugin = plugin;
    }

    void register(Commands commands) {
        commands.register(Commands.literal("jobs")
                .requires(s -> s.getSender().hasPermission("ballast.jobs"))
                .executes(c -> player(c, p -> new JobsMenu(plugin).open(p)))
                .then(Commands.literal("join").then(job().executes(c -> player(c, p -> join(p, jobId(c))))))
                .then(Commands.literal("quests").executes(c -> player(c, p -> {
                    if (plugin.quests() == null) {
                        plugin.messages().send(p, "quest.off");
                    } else {
                        plugin.quests().show(p);
                    }
                })))
                .then(Commands.literal("leave").then(job().executes(c -> player(c, p -> leave(p, jobId(c))))))
                .then(Commands.literal("top").then(job().executes(c -> {
                    top(c.getSource().getSender(), jobId(c));
                    return Command.SINGLE_SUCCESS;
                })))
                .then(Commands.literal("stats").requires(s -> s.getSender().hasPermission("ballast.admin"))
                        .executes(c -> {
                            stats(c.getSource().getSender(), 7);
                            return Command.SINGLE_SUCCESS;
                        })
                        .then(Commands.argument("days", IntegerArgumentType.integer(1, 365)).executes(c -> {
                            stats(c.getSource().getSender(), IntegerArgumentType.getInteger(c, "days"));
                            return Command.SINGLE_SUCCESS;
                        })))
                .build(), "Jobs", List.of("job"));
    }

    private void join(Player p, String id) {
        Messages messages = plugin.messages();
        Optional<Job> job = plugin.jobs().job(id);
        if (job.isEmpty()) {
            messages.send(p, "jobs.unknown", Placeholder.unparsed("job", id));
            return;
        }
        switch (plugin.jobs().join(p, job.get())) {
            case JOINED -> messages.send(p, "jobs.joined", name(p, job.get()));
            case ALREADY -> messages.send(p, "jobs.already", name(p, job.get()));
            case LOADING -> messages.send(p, "jobs.loading");
            case FULL -> messages.send(p, "jobs.full",
                    Placeholder.unparsed("max", Integer.toString(plugin.jobs().maxJobs())));
        }
    }

    private void leave(Player p, String id) {
        Messages messages = plugin.messages();
        Optional<Job> job = plugin.jobs().job(id);
        if (job.isEmpty()) {
            messages.send(p, "jobs.unknown", Placeholder.unparsed("job", id));
        } else if (plugin.jobs().leave(p, job.get())) {
            messages.send(p, "jobs.left", name(p, job.get()));
        } else {
            messages.send(p, "jobs.not-in", name(p, job.get()));
        }
    }

    private void top(CommandSender sender, String id) {
        Messages messages = plugin.messages();
        Optional<Job> job = plugin.jobs().job(id);
        if (job.isEmpty()) {
            messages.send(sender, "jobs.unknown", Placeholder.unparsed("job", id));
            return;
        }
        Accounts accounts = plugin.accounts();
        accounts.async(() -> {
            List<Map.Entry<UUID, Integer>> top = plugin.jobs().store().top(id, 10);
            messages.send(sender, "jobs.top.header", name(sender, job.get()));
            int rank = 1;
            for (Map.Entry<UUID, Integer> e : top) {
                String player = accounts.store().account(e.getKey()).map(Account::name).orElse("?");
                messages.send(sender, "jobs.top.line", Placeholder.unparsed("rank", Integer.toString(rank++)),
                        Placeholder.unparsed("player", player),
                        Placeholder.unparsed("level", Integer.toString(e.getValue())));
            }
        }, () -> messages.send(sender, "error"));
    }

    private void stats(CommandSender sender, int days) {
        Messages messages = plugin.messages();
        Accounts accounts = plugin.accounts();
        long target = plugin.jobs().hourly();
        accounts.async(() -> {
            List<JobStats> stats = plugin.jobs().store().stats(days);
            if (stats.isEmpty()) {
                messages.send(sender, "jobs.stats.empty");
                return;
            }
            messages.send(sender, "jobs.stats.header", Placeholder.unparsed("days", Integer.toString(days)),
                    Placeholder.unparsed("target", accounts.format(Money.of(target))));
            for (JobStats s : stats) {
                Component diff;
                if (s.minutes() == 0 || target == 0) {
                    diff = messages.get(sender, "jobs.stats.none");
                } else {
                    double ratio = s.hourly() / target - 1;
                    String percent = Long.toString(Math.round(Math.abs(ratio) * 100));
                    diff = Math.abs(ratio) <= CLOSE ? messages.get(sender, "jobs.stats.ok")
                            : messages.get(sender, ratio > 0 ? "jobs.stats.over" : "jobs.stats.under",
                                    Placeholder.unparsed("percent", percent));
                }
                String jobName = plugin.jobs().job(s.job()).map(j -> j.name(messages.language(sender)))
                        .orElse(s.job());
                messages.send(sender, "jobs.stats.line", Placeholder.unparsed("job", jobName),
                        Placeholder.unparsed("hourly", accounts.currency().format(s.hourly())),
                        Placeholder.unparsed("hours", String.format(Locale.ROOT, "%.1f", s.minutes() / 60.0)),
                        Placeholder.component("diff", diff));
            }
        }, () -> messages.send(sender, "error"));
    }

    private RequiredArgumentBuilder<CommandSourceStack, String> job() {
        return Commands.argument("job", StringArgumentType.word()).suggests((c, b) -> {
            String typed = b.getRemainingLowerCase();
            for (Job j : plugin.jobs().jobs()) {
                if (j.id().startsWith(typed)) {
                    b.suggest(j.id());
                }
            }
            return b.buildFuture();
        });
    }

    private static String jobId(CommandContext<CommandSourceStack> c) {
        return StringArgumentType.getString(c, "job").toLowerCase(Locale.ROOT);
    }

    private TagResolver name(CommandSender to, Job job) {
        return Placeholder.unparsed("job", job.name(plugin.messages().language(to)));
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
