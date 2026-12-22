package sh.aki.ballast.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import org.slf4j.Logger;
import sh.aki.ballast.velocity.bstats.Metrics;

/**
 * The proxy side: passes quick signals between the game servers when Redis is not used. A server sends one over
 * a player's connection and the proxy hands it to every other server with players on it; servers with nobody on
 * them don't need to hear quickly and read the database on their own.
 */
@Plugin(id = "ballasteconomy", name = "Ballast Economy", version = BuildInfo.VERSION,
        url = "https://github.com/AxAce67/BallastEconomy",
        description = "Economy, jobs, trading and land that keep themselves balanced.", authors = {"AxAce67"})
public final class BallastVelocity {

    static final MinecraftChannelIdentifier SIGNAL = MinecraftChannelIdentifier.create("ballast", "signal");

    private final ProxyServer proxy;
    private final Logger logger;
    private final Metrics.Factory metrics;

    @Inject
    public BallastVelocity(ProxyServer proxy, Logger logger, Metrics.Factory metrics) {
        this.metrics = metrics;
        this.proxy = proxy;
        this.logger = logger;
    }

    @Subscribe
    public void onInitialize(ProxyInitializeEvent event) {
        proxy.getChannelRegistrar().register(SIGNAL);
        logger.info("Ballast Economy {} is ready: passing signals between servers.", BuildInfo.VERSION);
        metrics.make(this, 36207);
    }

    @Subscribe
    public void onMessage(PluginMessageEvent event) {
        if (!SIGNAL.equals(event.getIdentifier())) {
            return;
        }
        // Never let it reach a player, nor a player's fake one reach a server.
        event.setResult(PluginMessageEvent.ForwardResult.handled());
        if (!(event.getSource() instanceof ServerConnection from) || event.getData().length > 256) {
            return;
        }
        byte[] data = event.getData();
        for (RegisteredServer server : proxy.getAllServers()) {
            if (!server.equals(from.getServer())) {
                server.sendPluginMessage(SIGNAL, data);
            }
        }
    }
}
