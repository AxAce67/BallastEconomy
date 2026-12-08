package sh.aki.ballast.paper;

import com.zaxxer.hikari.HikariDataSource;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import sh.aki.ballast.core.Database;
import sh.aki.ballast.core.EconomyStore;

/** The plugin on each game server. */
public final class BallastPlugin extends JavaPlugin {

    /** How often to look for money that moved on other servers. */
    private static final long WATCH_MILLIS = 2_000;

    private HikariDataSource database;
    private volatile Accounts accounts;
    private volatile Messages messages;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        PluginSettings settings;
        try {
            settings = PluginSettings.load(getConfig(), getDataFolder().toPath());
            messages = Messages.load(this, settings.language());
            database = Database.open(settings.database());
            EconomyStore store = new EconomyStore(database, settings.database().dialect(), settings.tablePrefix(),
                    settings.serverName(), System::currentTimeMillis);
            store.migrate();
            accounts = new Accounts(store, settings.currency(), getLogger());
            accounts.every(WATCH_MILLIS, new LedgerWatcher(accounts, this::messages, settings.serverName()));
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Could not start: check storage in config.yml", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        getServer().getPluginManager().registerEvents(new JoinListener(accounts, getLogger()), this);
        // After /reload or a late load, players already here need their accounts too.
        for (Player p : Bukkit.getOnlinePlayers()) {
            accounts.async(() -> accounts.join(p.getUniqueId(), p.getName()), () -> { });
        }
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS,
                event -> new EconomyCommands(this).register(event.registrar()));
        if (getServer().getPluginManager().getPlugin("Vault") != null
                || getServer().getPluginManager().getPlugin("VaultUnlocked") != null) {
            getServer().getServicesManager().register(net.milkbowl.vault.economy.Economy.class,
                    new VaultEconomy(this), this, ServicePriority.High);
            getLogger().info("Other plugins can use the money through Vault.");
        }
        getLogger().info("Ballast Economy " + getPluginMeta().getVersion() + " is ready (server "
                + settings.serverName() + ", " + settings.database().dialect().name().toLowerCase(java.util.Locale.ROOT) + ").");
    }

    @Override
    public void onDisable() {
        if (accounts != null) {
            accounts.close();
        }
        if (database != null) {
            database.close();
        }
    }

    /** Reads the currency and messages again. Database settings need a restart. */
    boolean reload() {
        try {
            reloadConfig();
            PluginSettings settings = PluginSettings.load(getConfig(), getDataFolder().toPath());
            messages = Messages.load(this, settings.language());
            accounts.currency(settings.currency());
            return true;
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Could not reload config.yml", e);
            return false;
        }
    }

    Accounts accounts() {
        return accounts;
    }

    Messages messages() {
        return messages;
    }
}
