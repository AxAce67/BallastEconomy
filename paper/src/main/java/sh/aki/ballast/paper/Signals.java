package sh.aki.ballast.paper;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.messaging.PluginMessageListener;
import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.JedisPooled;
import redis.clients.jedis.JedisPubSub;

/**
 * Quick word between servers that something changed ("money moved", "tuning changed"), so the others read the
 * database now instead of at their next check. Only a hint: the data is always in the database and every
 * server keeps checking it on its own, so a lost signal only means a few seconds' wait.
 *
 * <p>Goes through Redis when it is set up, otherwise through the Velocity proxy with Ballast on it.
 */
final class Signals {

    static final String LEDGER = "ledger";
    static final String TUNING = "tuning";
    static final String BOOSTS = "boosts";
    static final String CHANNEL = "ballast:signal";
    /** At most one signal per topic this often; one more is sent at the end of a burst, so none is lost. */
    private static final long QUIET_MILLIS = 50;

    interface Link {
        void send(String payload);

        void close();
    }

    private final BallastPlugin plugin;
    private final String server;
    private final Map<String, Runnable> handlers = new ConcurrentHashMap<>();
    private final Map<String, Long> lastSent = new ConcurrentHashMap<>();
    private final Map<String, AtomicBoolean> trailing = new ConcurrentHashMap<>();
    private final Map<String, AtomicBoolean> queued = new ConcurrentHashMap<>();
    private final ScheduledExecutorService timer =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "Ballast signals");
                t.setDaemon(true);
                return t;
            });
    private volatile Link link;

    Signals(BallastPlugin plugin, String server) {
        this.plugin = plugin;
        this.server = server;
    }

    void link(Link l) {
        this.link = l;
    }

    String kind() {
        Link l = link;
        return l == null ? "none" : l instanceof Redis ? "redis" : "proxy";
    }

    /** What to do when another server signals this topic. Runs on the worker thread. */
    void on(String topic, Runnable handler) {
        handlers.put(topic, handler);
    }

    /**
     * Tells the other servers. During a burst of the same topic one goes at once and one more at the end of each
     * quiet window, so the last change is always told. Any thread.
     */
    void send(String topic) {
        if (link == null) {
            return;
        }
        long now = System.currentTimeMillis();
        Long last = lastSent.get(topic);
        if (last != null && now - last < QUIET_MILLIS) {
            var pending = trailing.computeIfAbsent(topic, k -> new AtomicBoolean());
            if (pending.compareAndSet(false, true)) {
                timer.schedule(() -> {
                    pending.set(false);
                    lastSent.put(topic, System.currentTimeMillis());
                    publish(topic);
                }, QUIET_MILLIS - (now - last), TimeUnit.MILLISECONDS);
            }
            return;
        }
        lastSent.put(topic, now);
        publish(topic);
    }

    private void publish(String topic) {
        Link l = link;
        if (l == null) {
            return;
        }
        try {
            l.send(server + "|" + topic);
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.FINE, "Could not send a signal", e);
        }
    }

    void received(String payload) {
        int bar = payload.indexOf('|');
        if (bar < 0 || payload.substring(0, bar).equals(server)) {
            return;
        }
        String topic = payload.substring(bar + 1);
        Runnable h = handlers.get(topic);
        if (h == null) {
            return;
        }
        // Several arriving before the handler gets to run make one run; one arriving after it starts makes another.
        var q = queued.computeIfAbsent(topic, k -> new AtomicBoolean());
        if (q.compareAndSet(false, true)) {
            plugin.accounts().async(() -> {
                q.set(false);
                h.run();
            }, () -> q.set(false));
        }
    }

    void close() {
        timer.shutdownNow();
        Link l = link;
        link = null;
        if (l != null) {
            l.close();
        }
    }

    // --- Through the proxy ----------------------------------------------------------------------------------

    /** Plugin messages ride on a player's connection; the proxy passes them to the other servers. */
    static final class Proxy implements Link, PluginMessageListener {

        private final BallastPlugin plugin;
        private final Signals signals;

        Proxy(BallastPlugin plugin, Signals signals) {
            this.plugin = plugin;
            this.signals = signals;
            Bukkit.getMessenger().registerOutgoingPluginChannel(plugin, CHANNEL);
            Bukkit.getMessenger().registerIncomingPluginChannel(plugin, CHANNEL, this);
        }

        @Override
        public void send(String payload) {
            byte[] data = payload.getBytes(StandardCharsets.UTF_8);
            Runnable r = () -> {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    p.sendPluginMessage(plugin, CHANNEL, data);
                    return;
                }
            };
            if (Bukkit.isPrimaryThread()) {
                r.run();
            } else if (plugin.isEnabled()) {
                Bukkit.getScheduler().runTask(plugin, r);
            }
        }

        @Override
        public void onPluginMessageReceived(String channel, Player player, byte[] message) {
            // Only ever a hint to read the database again, so a player faking one gains nothing.
            if (CHANNEL.equals(channel) && message.length <= 256) {
                signals.received(new String(message, StandardCharsets.UTF_8));
            }
        }

        @Override
        public void close() {
            Bukkit.getMessenger().unregisterIncomingPluginChannel(plugin, CHANNEL);
            Bukkit.getMessenger().unregisterOutgoingPluginChannel(plugin, CHANNEL);
        }
    }

    // --- Through Redis --------------------------------------------------------------------------------------

    static final class Redis implements Link {

        private final JedisPooled pool;
        private final String channel;
        private final Thread listener;
        private final JedisPubSub sub;
        private volatile boolean open = true;

        Redis(BallastPlugin plugin, Signals signals, String host, int port, String password, String channel) {
            DefaultJedisClientConfig.Builder config = DefaultJedisClientConfig
                    .builder().clientName("ballast").timeoutMillis(5_000);
            if (!password.isEmpty()) {
                config.password(password);
            }
            this.pool = new JedisPooled(new HostAndPort(host, port),
                    config.build());
            this.channel = channel;
            this.sub = new JedisPubSub() {
                @Override
                public void onMessage(String ch, String message) {
                    signals.received(message);
                }
            };
            pool.ping();
            this.listener = new Thread(() -> {
                while (open) {
                    try {
                        pool.subscribe(sub, channel);
                    } catch (RuntimeException e) {
                        if (open) {
                            plugin.getLogger().warning("Lost Redis, trying again in 5 seconds: " + e.getMessage());
                            try {
                                Thread.sleep(5_000);
                            } catch (InterruptedException stop) {
                                return;
                            }
                        }
                    }
                }
            }, "Ballast Redis");
            listener.setDaemon(true);
            listener.start();
        }

        @Override
        public void send(String payload) {
            pool.publish(channel, payload);
        }

        @Override
        public void close() {
            open = false;
            try {
                if (sub.isSubscribed()) {
                    sub.unsubscribe();
                }
            } catch (RuntimeException ignored) {
                // Closing anyway.
            }
            pool.close();
            listener.interrupt();
        }
    }
}
