package sh.aki.ballast.core.jobs;

import java.util.UUID;
import sh.aki.ballast.core.Money;

/**
 * Earnings in one job since the last payout, ready to save: the whole money to pay, the points behind it, the
 * minutes the player was working, and the job's level and xp now (level 0: not known, so left as saved).
 */
public record Payout(UUID player, String job, Money money, double points, int minutes, int level, double xp) {
}
