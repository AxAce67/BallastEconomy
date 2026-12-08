package sh.aki.ballast.core.land;

/** What a player is on a piece of land. Owners and managers can do everything; the rest is set per land. */
public enum Role {
    OWNER, MANAGER, MEMBER, VISITOR, BANNED
}
