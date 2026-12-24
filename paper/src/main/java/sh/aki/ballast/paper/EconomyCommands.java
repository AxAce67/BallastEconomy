package sh.aki.ballast.paper;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import sh.aki.ballast.core.Account;
import sh.aki.ballast.core.LedgerEntry;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.Reason;
import sh.aki.ballast.core.Result;
import sh.aki.ballast.core.Status;

/** /balance, /pay, /baltop and /ballast. */
final class EconomyCommands {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("MM/dd HH:mm", Locale.ROOT)
            .withZone(ZoneId.systemDefault());

    private final BallastPlugin plugin;

    EconomyCommands(BallastPlugin plugin) {
        this.plugin = plugin;
    }

    void register(Commands commands) {
        commands.register(Commands.literal("balance")
                .requires(permission("ballast.balance"))
                .executes(c -> run(c, s -> balance(s, null)))
                .then(player().requires(permission("ballast.balance.others"))
                        .executes(c -> run(c, s -> balance(s, name(c)))))
                .build(), "Show a balance", List.of("bal", "money"));

        commands.register(Commands.literal("pay")
                .requires(permission("ballast.pay").and(s -> s.getSender() instanceof Player))
                .then(player().then(Commands.argument("amount", LongArgumentType.longArg(1))
                        .executes(c -> run(c, s -> pay((Player) s, name(c), amount(c))))))
                .build(), "Pay another player", List.of());

        commands.register(Commands.literal("baltop")
                .requires(permission("ballast.top"))
                .executes(c -> run(c, this::top))
                .build(), "The richest players", List.of("balancetop"));

        HelpCommand help = new HelpCommand(plugin);
        LiteralArgumentBuilder<CommandSourceStack> ballast = Commands.literal("ballast")
                .executes(c -> run(c, help::overview))
                .then(help.node());
        // Everyone may ask for help; everything else here is for admins.
        for (ArgumentBuilder<CommandSourceStack, ?> node : adminNodes()) {
            ballast.then(node.requires(permission("ballast.admin")));
        }
        commands.register(ballast.build(), "Help and administration of Ballast Economy", List.of());
    }

    private List<ArgumentBuilder<CommandSourceStack, ?>> adminNodes() {
        return List.of(
                Commands.literal("reload").executes(c -> run(c, this::reload)),
                Commands.literal("discord").then(Commands.literal("test").executes(c -> run(c, s -> {
                    Discord d = plugin.discord();
                    int n = d == null ? 0 : d.test();
                    if (n == 0) {
                        messages().send(s, "discord.test.none");
                    } else {
                        messages().send(s, "discord.test.sent", Placeholder.unparsed("count", Integer.toString(n)));
                    }
                }))),
                admin("give", 1, (s, n, a) -> change(s, n, a, Change.GIVE)),
                admin("take", 1, (s, n, a) -> change(s, n, a, Change.TAKE)),
                admin("set", 0, (s, n, a) -> change(s, n, a, Change.SET)),
                Commands.literal("history").then(player().executes(c -> run(c, s -> history(s, name(c))))),
                new TuneCommands(plugin).node(),
                new BoostCommands(plugin).node(),
                Commands.literal("import")
                        .executes(c -> run(c, s -> importFrom(s, "", false)))
                        .then(Commands.argument("plugin", StringArgumentType.word())
                                .suggests((c, b) -> {
                                    if (vault()) {
                                        new VaultImport(plugin).sources().forEach(b::suggest);
                                    }
                                    return b.buildFuture();
                                })
                                .executes(c -> run(c, s -> importFrom(s, c.getArgument("plugin", String.class), false)))
                                .then(Commands.literal("confirm").executes(c -> run(c, s -> importFrom(s,
                                        c.getArgument("plugin", String.class), true))))));
    }

    // --- Commands -------------------------------------------------------------------------------------------

    private void balance(CommandSender sender, String name) {
        if (name == null && !(sender instanceof Player)) {
            messages().send(sender, "players-only");
            return;
        }
        accounts().async(() -> {
            Optional<Account> target = name == null ? accounts().store().account(((Player) sender).getUniqueId())
                    : find(name);
            if (target.isEmpty()) {
                messages().send(sender, "player.unknown", Placeholder.unparsed("player", name));
                return;
            }
            Money balance = accounts().balance(target.get().id()).orElse(Money.ZERO);
            if (name == null) {
                messages().send(sender, "balance.self", amount("amount", balance));
            } else {
                messages().send(sender, "balance.other", amount("amount", balance),
                        Placeholder.unparsed("player", target.get().name()));
            }
        }, () -> messages().send(sender, "error"));
    }

    private void pay(Player sender, String name, Money amount) {
        accounts().async(() -> {
            Optional<Account> target = find(name);
            if (target.isEmpty()) {
                messages().send(sender, "player.unknown", Placeholder.unparsed("player", name));
                return;
            }
            UUID to = target.get().id();
            if (to.equals(sender.getUniqueId())) {
                messages().send(sender, "pay.self");
                return;
            }
            Result r = accounts().store().transfer(sender.getUniqueId(), to, amount, Reason.PAY, null);
            switch (r.status()) {
                case OK -> {
                    accounts().remember(sender.getUniqueId(), r.balance());
                    accounts().refresh(to);
                    messages().send(sender, "pay.sent", amount("amount", amount), amount("balance", r.balance()),
                            Placeholder.unparsed("player", target.get().name()));
                    Discord d = plugin.discord();
                    if (d != null) {
                        d.payment(sender.getName(), target.get().name(), amount);
                    }
                    Player receiver = Bukkit.getPlayer(to);
                    if (receiver != null) {
                        messages().send(receiver, "pay.received", amount("amount", amount),
                                Placeholder.unparsed("player", sender.getName()));
                    }
                }
                case NOT_ENOUGH -> {
                    accounts().refresh(sender.getUniqueId());
                    messages().send(sender, "pay.not-enough", amount("balance",
                            accounts().balance(sender.getUniqueId()).orElse(Money.ZERO)));
                }
                case TOO_MUCH -> messages().send(sender, "pay.too-much",
                        Placeholder.unparsed("player", target.get().name()));
                default -> messages().send(sender, "error");
            }
        }, () -> messages().send(sender, "error"));
    }

    private void top(CommandSender sender) {
        accounts().async(() -> {
            List<Account> top = accounts().store().top(10);
            if (top.isEmpty()) {
                messages().send(sender, "top.empty");
                return;
            }
            messages().send(sender, "top.header");
            for (int i = 0; i < top.size(); i++) {
                messages().send(sender, "top.line", Placeholder.unparsed("rank", Integer.toString(i + 1)),
                        Placeholder.unparsed("player", top.get(i).name()), amount("amount", top.get(i).balance()));
            }
        }, () -> messages().send(sender, "error"));
    }

    private void reload(CommandSender sender) {
        if (plugin.reload()) {
            messages().send(sender, "reloaded");
            if (plugin.webFailed()) {
                messages().send(sender, "web.failed");
            }
        } else {
            messages().send(sender, "reload-failed");
        }
    }

    private enum Change { GIVE, TAKE, SET }

    private void change(CommandSender sender, String name, Money amount, Change change) {
        accounts().async(() -> {
            Optional<Account> target = find(name);
            if (target.isEmpty()) {
                messages().send(sender, "player.unknown", Placeholder.unparsed("player", name));
                return;
            }
            UUID id = target.get().id();
            String note = sender.getName();
            Result r = switch (change) {
                case GIVE -> accounts().store().deposit(id, amount, Reason.ADMIN, note);
                case TAKE -> accounts().store().withdraw(id, amount, Reason.ADMIN, note);
                case SET -> accounts().store().set(id, amount, Reason.ADMIN, note);
            };
            switch (r.status()) {
                case OK -> {
                    accounts().remember(id, r.balance());
                    messages().send(sender, "admin.set", Placeholder.unparsed("player", target.get().name()),
                            amount("amount", r.balance()));
                }
                case NOT_ENOUGH -> messages().send(sender, "admin.not-enough",
                        Placeholder.unparsed("player", target.get().name()),
                        amount("amount", target.get().balance()));
                case TOO_MUCH -> messages().send(sender, "admin.too-much",
                        Placeholder.unparsed("player", target.get().name()));
                default -> messages().send(sender, "error");
            }
        }, () -> messages().send(sender, "error"));
    }

    private boolean vault() {
        return plugin.getServer().getPluginManager().getPlugin("Vault") != null
                || plugin.getServer().getPluginManager().getPlugin("VaultUnlocked") != null;
    }

    /** Copies balances from another economy plugin through Vault. */
    private void importFrom(CommandSender sender, String source, boolean confirmed) {
        if (!vault()) {
            messages().send(sender, "import.no-vault");
            return;
        }
        new VaultImport(plugin).run(sender, source, confirmed);
    }

    private void history(CommandSender sender, String name) {
        accounts().async(() -> {
            Optional<Account> target = find(name);
            if (target.isEmpty()) {
                messages().send(sender, "player.unknown", Placeholder.unparsed("player", name));
                return;
            }
            UUID id = target.get().id();
            List<LedgerEntry> entries = accounts().store().history(id, 10);
            if (entries.isEmpty()) {
                messages().send(sender, "history.empty");
                return;
            }
            messages().send(sender, "history.header", Placeholder.unparsed("player", target.get().name()));
            String lang = messages().language(sender);
            for (LedgerEntry e : entries) {
                boolean in = id.equals(e.payee());
                UUID otherId = in ? e.payer() : e.payee();
                Component other = Component.empty();
                if (otherId != null) {
                    String otherName = accounts().store().account(otherId).map(Account::name)
                            .orElse(otherId.toString());
                    other = messages().get(sender, in ? "from" : "to", Placeholder.unparsed("name", otherName));
                } else if (e.note() != null) {
                    other = Component.text("(").append(e.note().equals("listing") ? messages().get(sender, "note.listing")
                            : Items.shownNote(e.note())).append(Component.text(")"));
                }
                messages().send(sender, in ? "history.in" : "history.out",
                        Placeholder.unparsed("time", TIME.format(Instant.ofEpochMilli(e.at()))),
                        amount("amount", e.amount()),
                        Placeholder.unparsed("reason", messages().raw(lang, "reason." + e.reason().name())),
                        Placeholder.component("other", other));
            }
        }, () -> messages().send(sender, "error"));
    }

    // --- Helpers --------------------------------------------------------------------------------------------

    /** A player on this server by exact name first, then anyone who has played, by their latest name. */
    private Optional<Account> find(String name) throws SQLException {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            Optional<Account> a = accounts().store().account(online.getUniqueId());
            if (a.isPresent()) {
                return a;
            }
        }
        return accounts().store().byName(name);
    }

    private Accounts accounts() {
        return plugin.accounts();
    }

    private Messages messages() {
        return plugin.messages();
    }

    private TagResolver amount(String key, Money money) {
        return Placeholder.unparsed(key, accounts().format(money));
    }

    private static Predicate<CommandSourceStack> permission(String node) {
        return s -> s.getSender().hasPermission(node);
    }

    private static ArgumentBuilder<CommandSourceStack, ?> player() {
        return Commands.argument("player", StringArgumentType.word()).suggests(EconomyCommands::onlineNames);
    }

    private static CompletableFuture<Suggestions> onlineNames(CommandContext<CommandSourceStack> c,
            SuggestionsBuilder b) {
        String typed = b.getRemainingLowerCase();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getName().toLowerCase(Locale.ROOT).startsWith(typed)) {
                b.suggest(p.getName());
            }
        }
        return b.buildFuture();
    }

    private static String name(CommandContext<CommandSourceStack> c) {
        return StringArgumentType.getString(c, "player");
    }

    private static Money amount(CommandContext<CommandSourceStack> c) {
        return Money.of(LongArgumentType.getLong(c, "amount"));
    }

    private ArgumentBuilder<CommandSourceStack, ?> admin(String literal, long min, AdminAction action) {
        return Commands.literal(literal).then(player().then(Commands.argument("amount", LongArgumentType.longArg(min))
                .executes(c -> run(c, s -> action.run(s, name(c), amount(c))))));
    }

    private static int run(CommandContext<CommandSourceStack> c, Consumer<CommandSender> action) {
        action.accept(c.getSource().getSender());
        return Command.SINGLE_SUCCESS;
    }

    @FunctionalInterface
    private interface AdminAction {
        void run(CommandSender sender, String name, Money amount);
    }
}
