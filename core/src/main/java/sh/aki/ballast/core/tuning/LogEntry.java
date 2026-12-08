package sh.aki.ballast.core.tuning;

/**
 * A record of tuning: a change, a report, or the economy settling.
 *
 * @param kind AUTO (moved by the rules), ADMIN, ROLLBACK, MODE, DRIFT (reported only), SETTLED
 */
public record LogEntry(long id, long at, String key, double before, double after, String kind, String reason) {
}
