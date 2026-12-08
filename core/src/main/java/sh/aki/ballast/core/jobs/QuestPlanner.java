package sh.aki.ballast.core.jobs;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.function.ToDoubleFunction;
import sh.aki.ballast.core.Money;

/**
 * Picks a player's quests for a period. The same player, period and jobs always give the same quests, so every
 * server agrees. Quests ask for everyday things, as many as steady work earns in the given time.
 */
public final class QuestPlanner {

    private QuestPlanner() {
    }

    /**
     * @param hours how long the quest should take with steady work
     * @param bonus the reward, in hours of pay at the job's money per hour
     * @param moneyPerHour what an hour of steady work pays in each job
     * @param firstSlot slots are numbered from here
     */
    public static List<Quest> plan(UUID player, String period, List<Job> jobs, int count, double hours, double bonus,
            ToDoubleFunction<Job> moneyPerHour, int firstSlot) {
        List<Job> sorted = new ArrayList<>(jobs);
        sorted.sort(Comparator.comparing(Job::id));
        List<Quest> out = new ArrayList<>();
        if (sorted.isEmpty() || count <= 0) {
            return out;
        }
        Random random = new Random(player.getMostSignificantBits() * 31 + player.getLeastSignificantBits()
                + period.hashCode() * 1_000_003L);
        List<String> used = new ArrayList<>();
        int offset = random.nextInt(sorted.size());
        for (int i = 0; i < count; i++) {
            Job job = sorted.get((offset + i) % sorted.size());
            List<Map.Entry<String, Map.Entry<ActionType, Reward>>> choices = choices(job);
            if (choices.isEmpty()) {
                continue;
            }
            Map.Entry<String, Map.Entry<ActionType, Reward>> pick = choices.get(random.nextInt(choices.size()));
            for (int tries = 0; tries < 8 && used.contains(job.id() + pick.getKey()); tries++) {
                pick = choices.get(random.nextInt(choices.size()));
            }
            if (used.contains(job.id() + pick.getKey())) {
                // Fewer quests rather than the same one twice.
                continue;
            }
            used.add(job.id() + pick.getKey());
            ActionType type = pick.getValue().getKey();
            Reward reward = pick.getValue().getValue();
            int needed = (int) Math.max(1, Math.ceil(job.pointsPerHour() * hours / reward.points()));
            // Round to a tidy number for people to read.
            needed = tidy(needed);
            long money = Math.max(1, Math.round(moneyPerHour.applyAsDouble(job) * bonus));
            out.add(new Quest(player, period, firstSlot + i, job.id(), type, pick.getKey().substring(
                    pick.getKey().indexOf(':') + 1), needed, 0, Money.of(money), false));
        }
        return out;
    }

    /**
     * What a quest may ask for: the first two things each action of the job pays for, as written. Jobs list the
     * everyday things first (stone before diamonds), and something cheap can still be rare, so the order is the
     * better guide.
     */
    private static List<Map.Entry<String, Map.Entry<ActionType, Reward>>> choices(Job job) {
        List<Map.Entry<String, Map.Entry<ActionType, Reward>>> all = new ArrayList<>();
        for (Map.Entry<ActionType, Job.Rewards> e : job.actions().entrySet()) {
            int taken = 0;
            for (Map.Entry<String, Reward> r : e.getValue().entries()) {
                if (r.getValue().points() > 0 && taken < 2) {
                    all.add(Map.entry(e.getKey().key() + ":" + r.getKey(), Map.entry(e.getKey(), r.getValue())));
                    taken++;
                }
            }
        }
        return all;
    }

    static int tidy(int n) {
        if (n <= 20) {
            return n;
        }
        int step = n <= 100 ? 5 : n <= 500 ? 10 : 50;
        return (n + step - 1) / step * step;
    }
}
