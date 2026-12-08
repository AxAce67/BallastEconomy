package sh.aki.ballast.core.jobs;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import sh.aki.ballast.core.Money;

/**
 * Something to do for a bonus: {@code needed} of an action in a job, within a day or a week.
 *
 * @param period "d" and the day, or "w" and the week, e.g. "d20431"
 * @param target a block, item or entity key as written in the job, possibly with * in it
 */
public record Quest(UUID player, String period, int slot, String job, ActionType action, String target, int needed,
        int progress, Money reward, boolean done) {

    public boolean weekly() {
        return period.startsWith("w");
    }

    public boolean matches(String jobId, ActionType type, String what) {
        if (done || !job.equals(jobId) || action != type) {
            return false;
        }
        if (!target.contains("*")) {
            return target.equals(what);
        }
        String regex = ("\\Q" + target + "\\E").replace("*", "\\E.*\\Q");
        return Pattern.matches(regex, what.toLowerCase(Locale.ROOT));
    }

    public Quest withProgress(int p) {
        return new Quest(player, period, slot, job, action, target, needed, Math.min(needed, p), reward, done);
    }

    public Quest finished() {
        return new Quest(player, period, slot, job, action, target, needed, needed, reward, true);
    }

    public static String day(long epochDay) {
        return "d" + epochDay;
    }

    /** Weeks start on Monday. */
    public static String week(long epochDay) {
        return "w" + Math.floorDiv(epochDay + 3, 7);
    }

    /** The first day of a period, for clearing old ones out. */
    public static long firstDay(String period) {
        long n = Long.parseLong(period.substring(1));
        return period.startsWith("w") ? n * 7 - 3 : n;
    }
}
