package sh.aki.ballast.core.jobs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import sh.aki.ballast.core.Money;

/**
 * Earnings collected in memory between payouts, so mining a block does not mean a database write. Money is kept
 * with its fraction; only whole amounts are paid and the rest waits for the next payout. Thread safe.
 */
public final class Payroll {

    private record Key(UUID player, String job) {
    }

    private static final class Pending {
        final Pace pace = new Pace();
        double money;
        double points;
        final Set<Long> minutes = new HashSet<>();
    }

    private final Map<Key, Pending> pending = new HashMap<>();

    /** What an action earned after the pace was applied. */
    public record Earned(double points, double money, double xp) {
    }

    /**
     * Records an action.
     *
     * @param moneyPerPoint the job's rate times the level bonus
     */
    public synchronized Earned add(UUID player, Job job, Reward reward, double count, double moneyPerPoint,
            long now) {
        Pending p = pending.computeIfAbsent(new Key(player, job.id()), k -> new Pending());
        double raw = reward.points() * count;
        double cap = job.pointsPerHour() / 60 * 2;
        double counted = raw == 0 ? 0 : p.pace.admit(now, raw, cap);
        double share = raw == 0 ? 1 : counted / raw;
        double money = counted * moneyPerPoint;
        p.money += money;
        p.points += counted;
        p.minutes.add(now / 60_000);
        return new Earned(counted, money, reward.xp() * count * share);
    }

    /**
     * Takes what is ready to pay. {@code state} gives the player's level and xp in a job, or null if they no longer
     * have it. With {@code only}, just that player's earnings are taken and the rest of their state (fractions,
     * pace) is dropped: they are leaving. Without it, everyone's are taken and the fractions kept.
     */
    public synchronized List<Payout> drain(UUID only, BiFunction<UUID, String, Membership> state) {
        List<Payout> out = new ArrayList<>();
        for (Iterator<Map.Entry<Key, Pending>> it = pending.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Key, Pending> e = it.next();
            Key k = e.getKey();
            if (only != null && !only.equals(k.player())) {
                continue;
            }
            Pending p = e.getValue();
            if (p.points == 0 && p.money < 1) {
                if (only != null) {
                    it.remove();
                }
                continue;
            }
            long whole = (long) Math.floor(p.money + 1e-6);
            Membership m = state.apply(k.player(), k.job());
            out.add(new Payout(k.player(), k.job(), Money.of(whole), p.points, p.minutes.size(),
                    m == null ? 1 : m.level(), m == null ? 0 : m.xp()));
            p.money = Math.max(0, p.money - whole);
            p.points = 0;
            p.minutes.clear();
            if (only != null) {
                it.remove();
            }
        }
        return out;
    }
}
