package sh.aki.ballast.core;

/** Why money moved. Stored with every ledger entry, so the balancing can tell income from spending. */
public enum Reason {
    /** What a new player starts with. */
    STARTING,
    /** One player paying another. */
    PAY,
    /** Pay for work in a job; the note is the job id. */
    JOB,
    /** An admin giving, taking or setting money. */
    ADMIN,
    /** Another plugin, through Vault. */
    PLUGIN
}
