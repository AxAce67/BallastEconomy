# End-to-end bots

Bots that join a local Paper test server (offline mode, port 25660) and use the plugin like players.

`./ci.sh` runs the ones that need nothing but Paper, as CI does: it downloads the server and gives each test a fresh
world. The rest of this page is for running them by hand.

The bots speak 1.21.8 unless `BOT_VERSION` says otherwise, such as `BOT_VERSION=1.21.1`.
For a 26.1 server, set `BOT_VERSION=26.1` (the newest version the bot library speaks).
The server reads its console from a file, so the bots can run admin commands:

    tail -n +1 -f cmds | java -jar paper.jar --nogui

Then, from this folder after `npm install`:

    node forms.mjs /path/to/cmds   # every form, on versions with and without dialogs
    node help.mjs /path/to/cmds
    node web.mjs /path/to/cmds /path/to/plugins/BallastEconomy/economy.db
    node market.mjs /path/to/cmds
    node shop.mjs /path/to/cmds
    node trade.mjs /path/to/cmds
    node orders.mjs /path/to/cmds
    node land.mjs /path/to/cmds
    node land-edges.mjs /path/to/cmds
    node tuning.mjs /path/to/cmds /path/to/plugins/BallastEconomy/economy.db
    node prices.mjs /path/to/cmds /path/to/plugins/BallastEconomy/economy.db
    node land-deals.mjs /path/to/cmds /path/to/plugins/BallastEconomy/economy.db
    node quests.mjs /path/to/cmds /path/to/plugins/BallastEconomy/economy.db
    node signals.mjs /path/to/a/cmds /path/to/b/cmds [velocity port]
    node map.mjs /path/to/cmds [http://127.0.0.1:8100]   # with BlueMap installed
    node shop-map.mjs /path/to/server /path/to/cmds http://127.0.0.1:8190 [http://127.0.0.1:8100]   # with FeatherMap (and BlueMap), flat world
    node land-more.mjs /path/to/cmds
    node land-late.mjs /path/to/cmds /path/to/plugins/BallastEconomy/economy.db   # flat world
    ./land-tax.sh /path/to/economy.db /path/to/cmds '<restart command>'   # right after land-more
    node land-downtime.mjs /path/to/cmds
    ./land-downtime.sh /path/to/economy.db /path/to/cmds '<restart command>'   # right after land-downtime
    node web-links.mjs /path/to/cmds   # with web.enabled, prints sign-in links
    ./web.sh http://localhost:8130 <Alice's link> <Bob's link>
    node web-market.mjs /path/to/cmds   # with web.enabled and death.lose: 0.1
    ./web-market.sh http://localhost:8130 <Alice's link> <Bob's link>
    ./web-race.sh http://localhost:8130 <Alice's link> <Bob's link>   # after web-market.mjs on a fresh server
    node load.mjs /path/to/server-a /path/to/server-b 30 120   # two servers on PostgreSQL; ms between payments optional
    node placeholders.mjs /path/to/cmds /path/to/out.log   # with PlaceholderAPI installed
    node discord.mjs /path/to/cmds /path/to/posts.jsonl   # against a stand-in webhook on 127.0.0.1
    BOT_VERSION=1.21.11 node holes.mjs /path/to/cmds /path/to/plugins/BallastEconomy/economy.db   # 1.21.9 or newer, flat world
    node auction.mjs /path/to/cmds /path/to/plugins/BallastEconomy/economy.db

Start each from a fresh world and database. `auction.mjs` ends the auction early by editing the SQLite
database (needs `sqlite3`).

`lib.mjs` has the helpers, including filling in forms: dialogs, or the chest menus before 1.21.7 (mineflayer 4.39 sends that packet in an old
shape for 1.21.8).
