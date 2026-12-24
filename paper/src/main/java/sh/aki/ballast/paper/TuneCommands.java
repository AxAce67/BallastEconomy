package sh.aki.ballast.paper;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.sql.SQLException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.Reason;
import sh.aki.ballast.core.tuning.Flows;
import sh.aki.ballast.core.tuning.Knob;
import sh.aki.ballast.core.tuning.LogEntry;
import sh.aki.ballast.core.tuning.Mode;
import sh.aki.ballast.core.tuning.Reading;
import sh.aki.ballast.core.tuning.Tuner;
import sh.aki.ballast.core.tuning.Version;

/** /ballast tune: see how the economy is doing against its targets, and approve, fix or undo tuning. */
final class TuneCommands {

    private final BallastPlugin plugin;

    TuneCommands(BallastPlugin plugin) {
        this.plugin = plugin;
    }

    LiteralArgumentBuilder<CommandSourceStack> node() {
        return Commands.literal("tune")
                .executes(c -> run(c, this::status))
                .then(Commands.literal("auto").executes(c -> run(c, s -> work(s, t -> {
                    int n = t.auto();
                    msg(s, "tune.auto-on", Placeholder.unparsed("count", Integer.toString(n)));
                }))))
                .then(Commands.literal("fix").executes(c -> run(c, s -> work(s, t -> {
                    long id = t.fix("fixed by " + s.getName());
                    msg(s, "tune.fixed", Placeholder.unparsed("version", Long.toString(id)));
                }))))
                .then(Commands.literal("set").then(Commands.argument("key", StringArgumentType.word())
                        .suggests((c, b) -> {
                            Tuning t = plugin.tuning();
                            if (t != null) {
                                t.knobs().keySet().forEach(b::suggest);
                                b.suggest(Tuner.LAND);
                                b.suggest(Tuner.FEES);
                                if (plugin.jobs() != null) {
                                    plugin.jobs().jobs().forEach(j -> b.suggest(Tuner.jobKey(j.id())));
                                }
                            }
                            return b.buildFuture();
                        })
                        .then(Commands.argument("value", DoubleArgumentType.doubleArg(0.01, 100))
                                .executes(c -> run(c, s -> work(s, t -> {
                                    String key = StringArgumentType.getString(c, "key");
                                    double v = DoubleArgumentType.getDouble(c, "value");
                                    t.setByHand(key, v);
                                    msg(s, "tune.set", Placeholder.unparsed("key", key),
                                            Placeholder.unparsed("value", fmt(v)));
                                }))))))
                .then(Commands.literal("release").then(Commands.argument("key", StringArgumentType.word())
                        .executes(c -> run(c, s -> work(s, t -> {
                            String key = StringArgumentType.getString(c, "key");
                            t.release(key);
                            msg(s, "tune.released", Placeholder.unparsed("key", key));
                        })))))
                .then(Commands.literal("run").executes(c -> run(c, s -> work(s, t -> {
                    Tuner.Plan p = t.run();
                    msg(s, "tune.ran", Placeholder.unparsed("moved", Integer.toString(p.changes().size())),
                            Placeholder.unparsed("off", Integer.toString(p.drifts().size())));
                    status(s);
                }))))
                .then(Commands.literal("log").executes(c -> run(c, s -> work(s, t -> {
                    msg(s, "tune.log.title");
                    SimpleDateFormat f = new SimpleDateFormat("MM/dd HH:mm");
                    List<LogEntry> entries = t.store().log(15);
                    if (entries.isEmpty()) msg(s, "tune.none");
                    for (LogEntry e : entries) {
                        msg(s, "tune.log.line", Placeholder.unparsed("at", f.format(new Date(e.at()))),
                                Placeholder.unparsed("key", e.key()), Placeholder.unparsed("kind", e.kind()),
                                Placeholder.unparsed("before", fmt(e.before())),
                                Placeholder.unparsed("after", fmt(e.after())),
                                Placeholder.unparsed("reason", t.describe(s, e.reason())));
                    }
                }))))
                .then(Commands.literal("versions").executes(c -> run(c, s -> work(s, t -> {
                    msg(s, "tune.versions.title");
                    SimpleDateFormat f = new SimpleDateFormat("yyyy/MM/dd HH:mm");
                    List<Version> versions = t.store().versions(10);
                    if (versions.isEmpty()) msg(s, "tune.none");
                    for (Version v : versions) {
                        StringBuilder values = new StringBuilder();
                        v.values().forEach((k, x) -> values.append(k).append(" ×").append(fmt(x)).append("  "));
                        msg(s, "tune.versions.line", Placeholder.unparsed("id", Long.toString(v.id())),
                                Placeholder.unparsed("at", f.format(new Date(v.at()))),
                                Placeholder.unparsed("note", v.note()),
                                Placeholder.unparsed("values", values.toString().trim()));
                    }
                }))))
                .then(Commands.literal("rollback").then(Commands.argument("version", LongArgumentType.longArg(1))
                        .executes(c -> run(c, s -> work(s, t -> {
                            long v = LongArgumentType.getLong(c, "version");
                            msg(s, t.rollback(v) ? "tune.rolled-back" : "tune.no-version",
                                    Placeholder.unparsed("version", Long.toString(v)));
                        })))))
                .then(Commands.literal("money").executes(c -> run(c, s -> work(s, t -> money(s, t)))));
    }

    // --- Reports --------------------------------------------------------------------------------------------

    private void status(CommandSender s) {
        work(s, t -> {
            Tuning.Settings settings = settingsOf(t);
            Map<String, Knob> knobs = t.store().load();
            msg(s, "tune.status.title", Placeholder.unparsed("days", Integer.toString(settings.windowDays())));
            for (Reading r : t.readings(settings)) {
                Knob k = knobs.getOrDefault(r.key(), Knob.fresh(r.key()));
                String what = label(s, r.key());
                String mode = plugin.messages().raw(plugin.messages().language(s), "tune.mode."
                        + k.mode().name().toLowerCase(Locale.ROOT));
                if (r.key().equals(Tuner.FEES)) {
                    msg(s, r.enough() ? "tune.status.fees"
                                    : r.minutes() < settings.minSales() ? "tune.status.fees-little" : "tune.status.fees-new",
                            Placeholder.unparsed("what", what), Placeholder.unparsed("value", fmt(k.value())),
                            Placeholder.unparsed("mode", mode),
                            Placeholder.unparsed("prices", String.format(Locale.ROOT, "%+.1f%%", r.measured())),
                            Placeholder.unparsed("target", String.format(Locale.ROOT, "%+.1f%%", r.target())),
                            Placeholder.unparsed("sales", Long.toString(r.minutes())),
                            Placeholder.unparsed("need", Long.toString(settings.minSales())),
                            Placeholder.unparsed("drift", r.enough() ? Tuning.percent(r.desired() / k.value() - 1) : ""));
                    continue;
                }
                boolean money = r.key().equals(Tuner.LAND);
                String measured = money ? plugin.accounts().currency().format(r.measured())
                        : String.format(Locale.ROOT, "%,.0f pt", r.measured());
                String target = money ? plugin.accounts().currency().format(r.target())
                        : String.format(Locale.ROOT, "%,.0f pt", r.target());
                if (!r.enough()) {
                    msg(s, "tune.status.little", Placeholder.unparsed("what", what),
                            Placeholder.unparsed("value", fmt(k.value())), Placeholder.unparsed("mode", mode),
                            Placeholder.unparsed("minutes", Long.toString(r.minutes())),
                            Placeholder.unparsed("need", Long.toString(settings.minMinutes())));
                    continue;
                }
                double drift = r.desired() / k.value() - 1;
                msg(s, Math.abs(drift) > 0.15 ? "tune.status.off" : "tune.status.line",
                        Placeholder.unparsed("what", what), Placeholder.unparsed("value", fmt(k.value())),
                        Placeholder.unparsed("mode", mode), Placeholder.unparsed("measured", measured),
                        Placeholder.unparsed("target", target), Placeholder.unparsed("drift", Tuning.percent(drift)));
            }
            boolean anyAuto = knobs.values().stream().anyMatch(k -> k.mode() == Mode.AUTO);
            msg(s, anyAuto ? "tune.status.auto-hint" : "tune.status.fixed-hint");
        });
    }

    private void money(CommandSender s, Tuning t) throws SQLException {
        long week = System.currentTimeMillis() - 7 * 86_400_000L;
        Flows f = t.store().flows(week);
        Accounts a = plugin.accounts();
        msg(s, "tune.money.title");
        msg(s, "tune.money.supply", Placeholder.unparsed("supply", a.format(Money.of(f.supply()))),
                Placeholder.unparsed("accounts", Integer.toString(f.accounts())),
                Placeholder.unparsed("each", a.format(Money.of(f.accounts() == 0 ? 0 : f.supply() / f.accounts()))));
        // Held bids and orders go out and come back as sales: show them together, as what trading destroyed.
        long trade = 0;
        for (Reason r : new Reason[] {Reason.AUCTION, Reason.ORDER, Reason.MARKET}) {
            trade += f.in().getOrDefault(r, 0L) - f.out().getOrDefault(r, 0L);
        }
        for (Map.Entry<Reason, Long> e : f.in().entrySet()) {
            if (e.getKey() != Reason.AUCTION && e.getKey() != Reason.ORDER && e.getKey() != Reason.MARKET) {
                msg(s, "tune.money.in", Placeholder.unparsed("reason", reason(s, e.getKey())),
                        Placeholder.unparsed("amount", a.format(Money.of(e.getValue()))));
            }
        }
        for (Map.Entry<Reason, Long> e : f.out().entrySet()) {
            if (e.getKey() != Reason.AUCTION && e.getKey() != Reason.ORDER && e.getKey() != Reason.MARKET) {
                msg(s, "tune.money.out", Placeholder.unparsed("reason", reason(s, e.getKey())),
                        Placeholder.unparsed("amount", a.format(Money.of(e.getValue()))));
            }
        }
        if (trade != 0) {
            msg(s, trade < 0 ? "tune.money.out" : "tune.money.in", Placeholder.unparsed("reason",
                    plugin.messages().raw(plugin.messages().language(s), "tune.money.trading")),
                    Placeholder.unparsed("amount", a.format(Money.of(Math.abs(trade)))));
        }
        long net = f.totalIn() - f.totalOut();
        msg(s, "tune.money.net", Placeholder.unparsed("amount", (net < 0 ? "-" : "+")
                + a.format(Money.of(Math.abs(net)))));
    }

    private String reason(CommandSender s, Reason r) {
        return plugin.messages().raw(plugin.messages().language(s), "reason." + r.name());
    }

    private String label(CommandSender s, String key) {
        return plugin.tuning().label(s, key);
    }

    private Tuning.Settings settingsOf(Tuning t) {
        return t.settingsNow();
    }

    // --- Plumbing -------------------------------------------------------------------------------------------

    @FunctionalInterface
    private interface Work {
        void run(Tuning t) throws Exception;
    }

    private void work(CommandSender s, Work w) {
        Tuning t = plugin.tuning();
        if (t == null) {
            msg(s, "tune.off");
            return;
        }
        plugin.accounts().async(() -> w.run(t), () -> msg(s, "error"));
    }

    private void msg(CommandSender s, String key, TagResolver... r) {
        plugin.messages().send(s, key, r);
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.3f", v);
    }

    private int run(CommandContext<CommandSourceStack> c, Consumer<CommandSender> action) {
        action.accept(c.getSource().getSender());
        return Command.SINGLE_SUCCESS;
    }
}
