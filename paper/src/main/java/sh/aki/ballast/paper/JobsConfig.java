package sh.aki.ballast.paper;

import java.io.File;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import sh.aki.ballast.core.jobs.ActionType;
import sh.aki.ballast.core.jobs.Job;
import sh.aki.ballast.core.jobs.Leveling;
import sh.aki.ballast.core.jobs.Reward;

/** What jobs.yml says. */
record JobsConfig(Leveling leveling, Map<String, Job> jobs) {

    static JobsConfig load(File file) {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection l = y.getConfigurationSection("leveling");
        Leveling leveling = l == null ? Leveling.DEFAULT : new Leveling(
                l.getInt("max-level", Leveling.DEFAULT.maxLevel()),
                l.getDouble("xp-base", Leveling.DEFAULT.base()),
                l.getDouble("xp-exponent", Leveling.DEFAULT.exponent()),
                l.getDouble("bonus-per-level", Leveling.DEFAULT.bonusPerLevel()));

        Map<String, Job> jobs = new LinkedHashMap<>();
        ConfigurationSection all = y.getConfigurationSection("jobs");
        if (all != null) {
            for (String id : all.getKeys(false)) {
                ConfigurationSection j = all.getConfigurationSection(id);
                Map<String, String> names = new HashMap<>();
                ConfigurationSection n = j.getConfigurationSection("name");
                if (n != null) {
                    for (String lang : n.getKeys(false)) {
                        names.put(lang, n.getString(lang));
                    }
                } else if (j.isString("name")) {
                    names.put("en", j.getString("name"));
                }
                Map<ActionType, Job.Rewards> actions = new EnumMap<>(ActionType.class);
                for (ActionType type : ActionType.values()) {
                    ConfigurationSection a = j.getConfigurationSection(type.key());
                    if (a == null) {
                        continue;
                    }
                    Job.Rewards rewards = new Job.Rewards();
                    for (String target : a.getKeys(false)) {
                        rewards.add(target, reward(a, target));
                    }
                    actions.put(type, rewards);
                }
                jobs.put(id, new Job(id, names, j.getString("icon", "paper"), j.getDouble("points-per-hour", 1000),
                        actions));
            }
        }
        return new JobsConfig(leveling, jobs);
    }

    private static Reward reward(ConfigurationSection a, String target) {
        if (a.isConfigurationSection(target)) {
            ConfigurationSection r = a.getConfigurationSection(target);
            double points = r.getDouble("points", 0);
            return new Reward(points, r.getDouble("xp", points));
        }
        double points = a.getDouble(target, 0);
        return new Reward(points, points);
    }
}
