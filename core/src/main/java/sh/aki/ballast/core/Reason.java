package sh.aki.ballast.core;

/** Why money moved. Stored with every ledger entry, so the balancing can tell income from spending. */
public enum Reason {
    /** What a new player starts with. */
    STARTING,
    /** One player paying another. */
    PAY,
    /** Pay for work in a job; the note is the job id. */
    JOB,
    /** A sale on the market or in a shop: buyer to seller. The note says what was sold. */
    MARKET,
    /** Money given in a trade between two players. */
    TRADE,
    /** Money held for an auction bid, or given back when outbid. The note says which. */
    AUCTION,
    /** Money held for a buy order, or given back when it is cancelled or runs out. */
    ORDER,
    /** Buying, growing or shrinking land, and its daily tax. The note says which. */
    LAND,
    /** A fee kept by the server (listing fee, sales fee). The note says what for. */
    FEE,
    /** An admin giving, taking or setting money. */
    ADMIN,
    /** Lost on dying. */
    DEATH,
    /** Another plugin, through Vault. */
    PLUGIN
}
