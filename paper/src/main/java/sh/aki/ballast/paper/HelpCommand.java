package sh.aki.ballast.paper;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;

/**
 * /ballast help: what there is, by topic, and /ballast help &lt;topic&gt; with its commands. Everyone sees only the
 * commands they may use, of the parts that are switched on.
 */
final class HelpCommand {

    /** One command; its text is {@code help.<topic>.<name>}. */
    private record Line(String name, String permission, Predicate<BallastPlugin> on) {
    }

    /** A topic with a single command shows that command itself in the overview. */
    private record Topic(String name, Predicate<BallastPlugin> on, List<Line> lines) {

        String key(Line line) {
            return "help." + name + "." + line.name();
        }

        boolean single() {
            return lines.size() == 1;
        }
    }

    private static final String LAND_ADMIN = "ballast.land.admin";

    private static final List<Topic> TOPICS = List.of(
            topic("money", p -> true, List.of(
                    line("balance", "ballast.balance"),
                    line("others", "ballast.balance.others"),
                    line("pay", "ballast.pay"),
                    line("top", "ballast.top"))),
            topic("jobs", p -> p.jobs() != null, List.of(
                    line("open", "ballast.jobs"),
                    line("join", "ballast.jobs"),
                    line("leave", "ballast.jobs"),
                    new Line("quests", "ballast.jobs", p -> p.quests() != null),
                    line("top", "ballast.jobs"))),
            topic("market", p -> p.market() != null,
                    lines("ballast.market", "open", "sell", "price", "mine", "mail")),
            topic("auction", p -> p.auctions() != null, lines("ballast.market", "open", "start", "mine")),
            topic("orders", p -> p.orders() != null, lines("ballast.market", "open", "place", "mine")),
            topic("shop", p -> p.shops() != null, List.of(
                    line("open", "ballast.shop"),
                    line("find", "ballast.shop"),
                    line("list", "ballast.shop"),
                    new Line("map", "ballast.shop", BallastPlugin::shopsOnMap),
                    line("remove", "ballast.shop"))),
            topic("trade", p -> true, lines("ballast.trade", "ask")),
            topic("land", p -> p.land() != null, lines("ballast.land", "open", "claim", "show", "list", "trust", "ban",
                    "tax", "sell", "market", "plot", "rent", "abandon")),
            topic("web", HelpCommand::webPages, lines("ballast.web", "open")),
            topic("admin", p -> true, List.of(
                    line("change", "ballast.admin"),
                    line("history", "ballast.admin"),
                    line("tune", "ballast.admin"),
                    new Line("boost", "ballast.admin", p -> p.jobs() != null),
                    new Line("jobs", "ballast.admin", p -> p.jobs() != null),
                    line("import", "ballast.admin"),
                    line("discord", "ballast.admin"),
                    line("reload", "ballast.admin"),
                    new Line("land", LAND_ADMIN, p -> p.land() != null),
                    new Line("collect", LAND_ADMIN, p -> p.land() != null),
                    new Line("bypass", LAND_ADMIN, p -> p.land() != null))));

    private final BallastPlugin plugin;

    HelpCommand(BallastPlugin plugin) {
        this.plugin = plugin;
    }

    LiteralArgumentBuilder<CommandSourceStack> node() {
        LiteralArgumentBuilder<CommandSourceStack> help = Commands.literal("help").executes(c -> {
            overview(c.getSource().getSender());
            return Command.SINGLE_SUCCESS;
        });
        for (Topic topic : TOPICS) {
            if (!topic.single()) {
                help.then(Commands.literal(topic.name())
                        .requires(s -> !visible(s.getSender(), topic).isEmpty())
                        .executes(c -> {
                            show(c.getSource().getSender(), topic);
                            return Command.SINGLE_SUCCESS;
                        }));
            }
        }
        return help;
    }

    void overview(CommandSender to) {
        Messages m = plugin.messages();
        m.send(to, "help.header", Placeholder.unparsed("version", plugin.getPluginMeta().getVersion()));
        for (Topic topic : TOPICS) {
            List<Line> lines = visible(to, topic);
            if (!lines.isEmpty()) {
                m.send(to, topic.single() ? topic.key(lines.get(0)) : "help." + topic.name());
            }
        }
    }

    private void show(CommandSender to, Topic topic) {
        Messages m = plugin.messages();
        m.send(to, "help." + topic.name() + ".title");
        visible(to, topic).forEach(line -> m.send(to, topic.key(line)));
        m.send(to, "help.back");
    }

    private List<Line> visible(CommandSender to, Topic topic) {
        return !topic.on().test(plugin) ? List.of() : topic.lines().stream()
                .filter(l -> to.hasPermission(l.permission()) && l.on().test(plugin)).toList();
    }

    /** Whether there are web pages: here, or on another server whose address an admin has set. */
    private static boolean webPages(BallastPlugin plugin) {
        String url = plugin.getConfig().getString("web.url", "").trim();
        return !url.isEmpty() && (plugin.getConfig().getBoolean("web.enabled", false)
                || !url.equals("http://localhost:8130"));
    }

    /** Every message the help uses. */
    static List<String> keys() {
        return Stream.concat(Stream.of("help.header", "help.back"), TOPICS.stream().flatMap(t -> Stream.concat(
                t.single() ? Stream.of() : Stream.of("help." + t.name(), "help." + t.name() + ".title"),
                t.lines().stream().map(t::key)))).toList();
    }

    private static Topic topic(String name, Predicate<BallastPlugin> on, List<Line> lines) {
        return new Topic(name, on, lines);
    }

    private static List<Line> lines(String permission, String... names) {
        return Stream.of(names).map(n -> line(n, permission)).toList();
    }

    private static Line line(String name, String permission) {
        return new Line(name, permission, p -> true);
    }
}
