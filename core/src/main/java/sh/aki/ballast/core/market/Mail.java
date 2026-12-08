package sh.aki.ballast.core.market;

/** Something waiting in a player's mailbox: an item bought, or one returned (expired or cancelled). */
public record Mail(long id, String item, String note, long created) {
}
