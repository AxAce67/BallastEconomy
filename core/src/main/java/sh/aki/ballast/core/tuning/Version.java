package sh.aki.ballast.core.tuning;

import java.util.Map;

/** A saved set of values to come back to. */
public record Version(long id, long at, String note, Map<String, Double> values) {
}
