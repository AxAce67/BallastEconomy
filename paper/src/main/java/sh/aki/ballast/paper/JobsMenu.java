package sh.aki.ballast.paper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import sh.aki.ballast.core.jobs.ActionType;
import sh.aki.ballast.core.jobs.Job;
import sh.aki.ballast.core.jobs.Membership;
import sh.aki.ballast.core.jobs.Reward;

/** /jobs: every job with its level and pay; click to join, right-click to leave. */
final class JobsMenu {

    private static final int[] SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33,
            34};
    private static final int BAR = 10;

    private final BallastPlugin plugin;

    JobsMenu(BallastPlugin plugin) {
        this.plugin = plugin;
    }

    void open(Player player) {
        JobService jobs = plugin.jobs();
        Messages messages = plugin.messages();
        Menu menu = new Menu(5, messages.get(player, "jobs.menu.title"));
        Map<String, Membership> mine = jobs.of(player.getUniqueId());
        int i = 0;
        for (Job job : jobs.jobs()) {
            if (i >= SLOTS.length) {
                break;
            }
            Membership m = mine.get(job.id());
            menu.set(SLOTS[i++], icon(player, job, m), click -> {
                if (click.getClick() == ClickType.RIGHT || click.getClick() == ClickType.SHIFT_RIGHT) {
                    if (jobs.leave(player, job)) {
                        messages.send(player, "jobs.left", job(player, job));
                    }
                } else {
                    switch (jobs.join(player, job)) {
                        case JOINED -> messages.send(player, "jobs.joined", job(player, job));
                        case ALREADY -> messages.send(player, "jobs.already", job(player, job));
                        case LOADING -> messages.send(player, "jobs.loading");
                        case FULL -> messages.send(player, "jobs.full",
                                Placeholder.unparsed("max", Integer.toString(jobs.maxJobs())));
                    }
                }
                open(player);
            });
        }
        ItemStack info = new ItemStack(Material.BOOK);
        info.editMeta(meta -> meta.displayName(plain(messages.get(player, "jobs.menu.count",
                Placeholder.unparsed("count", Long.toString(jobs.activeCount(player.getUniqueId()))),
                Placeholder.unparsed("max", Integer.toString(jobs.maxJobs()))))));
        menu.set(40, info, null);
        player.openInventory(menu.getInventory());
    }

    private ItemStack icon(Player player, Job job, Membership m) {
        JobService jobs = plugin.jobs();
        Messages messages = plugin.messages();
        Accounts accounts = plugin.accounts();
        Material material = Material.matchMaterial(job.icon());
        ItemStack item = new ItemStack(material != null && material.isItem() ? material : Material.PAPER);
        boolean active = m != null && m.active();
        int level = m == null ? 1 : m.level();
        double progress = m == null ? 0 : m.progress(jobs.config().leveling());
        double rate = jobs.rate(job, level);

        List<Component> lore = new ArrayList<>();
        lore.add(messages.get(player, active ? "jobs.menu.active" : "jobs.menu.inactive"));
        lore.add(messages.get(player, "jobs.menu.level", Placeholder.unparsed("level", Integer.toString(level)),
                Placeholder.component("bar", bar(progress)),
                Placeholder.unparsed("percent", Integer.toString((int) Math.floor(progress * 100)))));
        lore.add(messages.get(player, "jobs.menu.hourly",
                Placeholder.unparsed("amount", accounts.currency().format(rate * job.pointsPerHour()))));
        lore.add(Component.empty());
        lore.add(messages.get(player, "jobs.menu.rewards"));
        for (Map.Entry<String, Reward> r : bestRewards(job)) {
            lore.add(messages.get(player, "jobs.menu.reward", Placeholder.component("target", target(player, r.getKey())),
                    Placeholder.unparsed("amount", accounts.currency().format(r.getValue().points() * rate))));
        }
        lore.add(Component.empty());
        lore.add(messages.get(player, active ? "jobs.menu.leave" : "jobs.menu.join"));

        item.editMeta(meta -> {
            meta.displayName(plain(Component.text(job.name(messages.language(player)), NamedTextColor.WHITE,
                    TextDecoration.BOLD)));
            meta.lore(lore.stream().map(JobsMenu::plain).toList());
            meta.setEnchantmentGlintOverride(active);
            hideDetails(meta);
        });
        return item;
    }

    /** The four best-paying rewards, any action. */
    private static List<Map.Entry<String, Reward>> bestRewards(Job job) {
        List<Map.Entry<String, Reward>> all = new ArrayList<>();
        for (Map.Entry<ActionType, Job.Rewards> a : job.actions().entrySet()) {
            all.addAll(a.getValue().entries());
        }
        all.sort(Comparator.comparingDouble((Map.Entry<String, Reward> e) -> e.getValue().points()).reversed());
        return all.subList(0, Math.min(4, all.size()));
    }

    /** A block, item or mob in the player's language; other targets as written. */
    private Component target(Player player, String key) {
        Messages messages = plugin.messages();
        if (key.equals("*")) {
            return messages.get(player, "jobs.target.any");
        }
        if (key.equals("chunk")) {
            return messages.get(player, "jobs.target.chunk");
        }
        if (!key.contains("*")) {
            Material m = Material.matchMaterial(key);
            if (m != null) {
                return Component.translatable(m);
            }
            EntityType e = Registry.ENTITY_TYPE.get(NamespacedKey.minecraft(key));
            if (e != null) {
                return Component.translatable(e);
            }
        }
        // Patterns such as *_log; one that an admin added has a name only if they wrote one.
        String name = "jobs.target." + key;
        return messages.has(name) ? messages.get(player, name) : Component.text(key);
    }

    private static Component bar(double progress) {
        int filled = (int) Math.round(progress * BAR);
        return Component.text("▮".repeat(filled), NamedTextColor.GREEN)
                .append(Component.text("▮".repeat(BAR - filled), NamedTextColor.DARK_GRAY));
    }

    private static Component plain(Component c) {
        return c.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private static void hideDetails(ItemMeta meta) {
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
    }

    private TagResolver job(Player player, Job job) {
        return Placeholder.unparsed("job", job.name(plugin.messages().language(player)));
    }
}
