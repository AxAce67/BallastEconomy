package sh.aki.ballast.core.jobs;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A job: its names, icon and what each action pays.
 *
 * @param pointsPerHour how many points a player doing this job steadily earns in an hour. Sets the money per
 *     point, so every job pays about the target hourly income, and the pace above which rewards shrink.
 */
public record Job(String id, Map<String, String> names, String icon, double pointsPerHour,
        Map<ActionType, Rewards> actions) {

    public Job {
        if (!id.matches("[a-z0-9_]{1,32}")) {
            throw new IllegalArgumentException("job ids use a-z, 0-9 and _: " + id);
        }
        if (!(pointsPerHour > 0)) {
            throw new IllegalArgumentException(id + ": points-per-hour must be above 0");
        }
        names = Map.copyOf(names);
        // EnumMap's copy constructor refuses an empty plain map.
        EnumMap<ActionType, Rewards> copy = new EnumMap<>(ActionType.class);
        copy.putAll(actions);
        actions = copy;
    }

    /** The name in this language, else English, else the id. */
    public String name(String lang) {
        return names.getOrDefault(lang, names.getOrDefault("en", id));
    }

    public Optional<Reward> reward(ActionType type, String target) {
        Rewards r = actions.get(type);
        return r == null ? Optional.empty() : r.find(target);
    }

    public boolean does(ActionType type) {
        return actions.containsKey(type);
    }

    /** Rewards by target: exact keys first, then patterns with * in the order given, e.g. "*_ore". */
    public static final class Rewards {

        private final Map<String, Reward> exact = new HashMap<>();
        private final List<Map.Entry<Pattern, Reward>> patterns = new ArrayList<>();
        private final List<Map.Entry<String, Reward>> all = new ArrayList<>();

        /** Every target as written, in order. */
        public List<Map.Entry<String, Reward>> entries() {
            return List.copyOf(all);
        }

        public Rewards add(String target, Reward reward) {
            String key = target.toLowerCase(Locale.ROOT);
            all.add(Map.entry(key, reward));
            if (key.contains("*")) {
                String regex = ("\\Q" + key + "\\E").replace("*", "\\E.*\\Q");
                patterns.add(Map.entry(Pattern.compile(regex), reward));
            } else {
                exact.put(key, reward);
            }
            return this;
        }

        public Optional<Reward> find(String target) {
            Reward r = exact.get(target);
            if (r != null) {
                return Optional.of(r);
            }
            for (Map.Entry<Pattern, Reward> e : patterns) {
                if (e.getKey().matcher(target).matches()) {
                    return Optional.of(e.getValue());
                }
            }
            return Optional.empty();
        }
    }
}
