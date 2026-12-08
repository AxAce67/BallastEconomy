package sh.aki.ballast.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.plugin.Plugin;
import org.slf4j.Logger;

/** The proxy side: passes messages between the game servers when Redis is not used. */
@Plugin(id = "ballasteconomy", name = "Ballast Economy", version = BuildInfo.VERSION,
        url = "https://github.com/AxAce67/BallastEconomy",
        description = "Economy, jobs, trading and land that keep themselves balanced.", authors = {"AxAce67"})
public final class BallastVelocity {

    private final Logger logger;

    @Inject
    public BallastVelocity(Logger logger) {
        this.logger = logger;
    }

    @Subscribe
    public void onInitialize(ProxyInitializeEvent event) {
        logger.info("Ballast Economy {} is ready.", BuildInfo.VERSION);
    }
}
