package sh.aki.ballast.core.tuning;

import java.util.Map;
import sh.aki.ballast.core.Reason;

/**
 * Money made and money destroyed over a stretch of time, by reason, and all the money there is.
 *
 * @param in money that came from nowhere (jobs, starting balances, admins, other plugins)
 * @param out money that went nowhere (fees, land, tax, other plugins)
 */
public record Flows(Map<Reason, Long> in, Map<Reason, Long> out, long supply, int accounts) {

    public long totalIn() {
        return in.values().stream().mapToLong(Long::longValue).sum();
    }

    public long totalOut() {
        return out.values().stream().mapToLong(Long::longValue).sum();
    }
}
