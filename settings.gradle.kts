rootProject.name = "BallastEconomy"

// core: plain Java with no server API (money, ledger, storage, balancing), so it can be tested on its own.
// paper: the plugin on each game server. velocity: the proxy side, for cross-server messages.
include(":core", ":paper", ":velocity")
