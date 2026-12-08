package sh.aki.ballast.paper;

import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Level;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import net.milkbowl.vault.economy.EconomyResponse.ResponseType;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.java.JavaPlugin;
import sh.aki.ballast.core.Account;
import sh.aki.ballast.core.Money;
import sh.aki.ballast.core.Reason;
import sh.aki.ballast.core.Result;

/**
 * Our money for other plugins, through Vault. Vault wants answers right away, so these calls go to the database
 * on the calling thread. Amounts are whole: deposits round down and withdrawals round up, so rounding never
 * makes money. Each change is recorded with the name of the plugin that asked for it. Worlds are ignored: the
 * money is the same everywhere. Banks are not supported.
 */
@SuppressWarnings("deprecation") // Vault's name-based methods are deprecated but still called by older plugins.
final class VaultEconomy implements Economy {

    private static final StackWalker STACK = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

    private final BallastPlugin plugin;

    VaultEconomy(BallastPlugin plugin) {
        this.plugin = plugin;
    }

    private Accounts accounts() {
        return plugin.accounts();
    }

    @Override
    public boolean isEnabled() {
        return plugin.isEnabled();
    }

    @Override
    public String getName() {
        return "BallastEconomy";
    }

    @Override
    public boolean hasBankSupport() {
        return false;
    }

    @Override
    public int fractionalDigits() {
        return 0;
    }

    @Override
    public String format(double amount) {
        return accounts().format(Money.of(Math.max(0, (long) Math.floor(amount))));
    }

    @Override
    public String currencyNamePlural() {
        return accounts().currency().name();
    }

    @Override
    public String currencyNameSingular() {
        return accounts().currency().name();
    }

    // --- Accounts -------------------------------------------------------------------------------------------

    @Override
    public boolean hasAccount(OfflinePlayer player) {
        return account(player.getUniqueId()).isPresent();
    }

    @Override
    public boolean hasAccount(String name) {
        return byName(name).isPresent();
    }

    @Override
    public boolean hasAccount(String name, String world) {
        return hasAccount(name);
    }

    @Override
    public boolean hasAccount(OfflinePlayer player, String world) {
        return hasAccount(player);
    }

    @Override
    public boolean createPlayerAccount(OfflinePlayer player) {
        try {
            String name = player.getName() != null ? player.getName() : player.getUniqueId().toString();
            accounts().store().open(player.getUniqueId(), name, accounts().currency().startingBalance());
            return true;
        } catch (SQLException e) {
            fail(e);
            return false;
        }
    }

    @Override
    public boolean createPlayerAccount(String name) {
        OfflinePlayer p = Bukkit.getOfflinePlayerIfCached(name);
        return p != null && createPlayerAccount(p);
    }

    @Override
    public boolean createPlayerAccount(String name, String world) {
        return createPlayerAccount(name);
    }

    @Override
    public boolean createPlayerAccount(OfflinePlayer player, String world) {
        return createPlayerAccount(player);
    }

    // --- Balances -------------------------------------------------------------------------------------------

    @Override
    public double getBalance(OfflinePlayer player) {
        return balance(player.getUniqueId());
    }

    @Override
    public double getBalance(String name) {
        return byName(name).map(a -> balance(a.id())).orElse(0.0);
    }

    @Override
    public double getBalance(String name, String world) {
        return getBalance(name);
    }

    @Override
    public double getBalance(OfflinePlayer player, String world) {
        return getBalance(player);
    }

    @Override
    public boolean has(OfflinePlayer player, double amount) {
        return amount <= 0 || balance(player.getUniqueId()) >= Math.ceil(amount);
    }

    @Override
    public boolean has(String name, double amount) {
        return amount <= 0 || getBalance(name) >= Math.ceil(amount);
    }

    @Override
    public boolean has(String name, String world, double amount) {
        return has(name, amount);
    }

    @Override
    public boolean has(OfflinePlayer player, String world, double amount) {
        return has(player, amount);
    }

    // --- Changes --------------------------------------------------------------------------------------------

    @Override
    public EconomyResponse withdrawPlayer(OfflinePlayer player, double amount) {
        return withdraw(player.getUniqueId(), amount);
    }

    @Override
    public EconomyResponse withdrawPlayer(String name, double amount) {
        return byName(name).map(a -> withdraw(a.id(), amount)).orElseGet(() -> failure(amount, "No such player"));
    }

    @Override
    public EconomyResponse withdrawPlayer(String name, String world, double amount) {
        return withdrawPlayer(name, amount);
    }

    @Override
    public EconomyResponse withdrawPlayer(OfflinePlayer player, String world, double amount) {
        return withdrawPlayer(player, amount);
    }

    @Override
    public EconomyResponse depositPlayer(OfflinePlayer player, double amount) {
        if (account(player.getUniqueId()).isEmpty() && !createPlayerAccount(player)) {
            return failure(amount, "No such player");
        }
        return deposit(player.getUniqueId(), amount);
    }

    @Override
    public EconomyResponse depositPlayer(String name, double amount) {
        Optional<Account> a = byName(name);
        if (a.isPresent()) {
            return deposit(a.get().id(), amount);
        }
        OfflinePlayer p = Bukkit.getOfflinePlayerIfCached(name);
        return p != null ? depositPlayer(p, amount) : failure(amount, "No such player");
    }

    @Override
    public EconomyResponse depositPlayer(String name, String world, double amount) {
        return depositPlayer(name, amount);
    }

    @Override
    public EconomyResponse depositPlayer(OfflinePlayer player, String world, double amount) {
        return depositPlayer(player, amount);
    }

    private EconomyResponse withdraw(UUID id, double amount) {
        if (!(amount >= 0) || Double.isInfinite(amount)) {
            return failure(amount, "Amount must be zero or more");
        }
        long whole = (long) Math.ceil(amount);
        if (whole == 0) {
            return new EconomyResponse(0, balance(id), ResponseType.SUCCESS, null);
        }
        return respond(id, amount, () -> accounts().store().withdraw(id, Money.of(whole), Reason.PLUGIN, caller()));
    }

    private EconomyResponse deposit(UUID id, double amount) {
        if (!(amount >= 0) || Double.isInfinite(amount)) {
            return failure(amount, "Amount must be zero or more");
        }
        long whole = (long) Math.floor(amount);
        if (whole == 0) {
            return new EconomyResponse(0, balance(id), ResponseType.SUCCESS, null);
        }
        return respond(id, amount, () -> accounts().store().deposit(id, Money.of(whole), Reason.PLUGIN, caller()));
    }

    private EconomyResponse respond(UUID id, double amount, Change change) {
        try {
            Result r = change.run();
            return switch (r.status()) {
                case OK -> {
                    accounts().remember(id, r.balance());
                    yield new EconomyResponse(amount, r.balance().amount(), ResponseType.SUCCESS, null);
                }
                case NOT_ENOUGH -> failure(amount, "Not enough money");
                case NO_ACCOUNT -> failure(amount, "No such player");
                case TOO_MUCH -> failure(amount, "Balance would be too large");
                case INVALID -> failure(amount, "Invalid amount");
            };
        } catch (SQLException e) {
            fail(e);
            return failure(amount, "Database error");
        }
    }

    private EconomyResponse failure(double amount, String why) {
        return new EconomyResponse(amount, 0, ResponseType.FAILURE, why);
    }

    // --- Banks: not supported -------------------------------------------------------------------------------

    private static EconomyResponse noBanks() {
        return new EconomyResponse(0, 0, ResponseType.NOT_IMPLEMENTED, "Banks are not supported");
    }

    @Override
    public EconomyResponse createBank(String name, String player) {
        return noBanks();
    }

    @Override
    public EconomyResponse createBank(String name, OfflinePlayer player) {
        return noBanks();
    }

    @Override
    public EconomyResponse deleteBank(String name) {
        return noBanks();
    }

    @Override
    public EconomyResponse bankBalance(String name) {
        return noBanks();
    }

    @Override
    public EconomyResponse bankHas(String name, double amount) {
        return noBanks();
    }

    @Override
    public EconomyResponse bankWithdraw(String name, double amount) {
        return noBanks();
    }

    @Override
    public EconomyResponse bankDeposit(String name, double amount) {
        return noBanks();
    }

    @Override
    public EconomyResponse isBankOwner(String name, String playerName) {
        return noBanks();
    }

    @Override
    public EconomyResponse isBankOwner(String name, OfflinePlayer player) {
        return noBanks();
    }

    @Override
    public EconomyResponse isBankMember(String name, String playerName) {
        return noBanks();
    }

    @Override
    public EconomyResponse isBankMember(String name, OfflinePlayer player) {
        return noBanks();
    }

    @Override
    public List<String> getBanks() {
        return List.of();
    }

    // --- Helpers --------------------------------------------------------------------------------------------

    private double balance(UUID id) {
        try {
            return accounts().balance(id).map(Money::amount).orElse(0L);
        } catch (SQLException e) {
            fail(e);
            return 0;
        }
    }

    private Optional<Account> account(UUID id) {
        try {
            return accounts().store().account(id);
        } catch (SQLException e) {
            fail(e);
            return Optional.empty();
        }
    }

    private Optional<Account> byName(String name) {
        if (name == null) {
            return Optional.empty();
        }
        try {
            return accounts().store().byName(name);
        } catch (SQLException e) {
            fail(e);
            return Optional.empty();
        }
    }

    private void fail(SQLException e) {
        plugin.getLogger().log(Level.SEVERE, "Database error in a Vault call", e);
    }

    /** The plugin that called Vault, for the ledger. */
    private static String caller() {
        return STACK.walk(frames -> frames
                .map(StackWalker.StackFrame::getDeclaringClass)
                .filter(c -> c.getClassLoader() != VaultEconomy.class.getClassLoader())
                .map(VaultEconomy::pluginOf)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null));
    }

    private static String pluginOf(Class<?> c) {
        try {
            return JavaPlugin.getProvidingPlugin(c).getName();
        } catch (IllegalArgumentException | IllegalStateException e) {
            return null;
        }
    }

    @FunctionalInterface
    private interface Change {
        Result run() throws SQLException;
    }
}
