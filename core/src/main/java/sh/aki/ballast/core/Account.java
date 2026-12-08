package sh.aki.ballast.core;

import java.util.UUID;

/** A player's account. The name is the last one seen, for lookups and lists. */
public record Account(UUID id, String name, Money balance) {
}
