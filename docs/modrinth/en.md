One plugin for money, jobs, trading and land.

You only set targets, such as how much an hour of work should earn. Job pay and land prices are worked out from them. After that, the plugin measures every day what players really earn and how prices move, and tells you when something drifts from its target. It can also correct things by itself.

## Features

- Send money with `/pay` and see the richest players with `/baltop`. Every change is recorded
- Playing earns money in 13 jobs, such as mining, farming, fishing, building and brewing. There are levels, and daily and weekly quests
- Buy and sell items on a market (`/ah`), in auctions, with buy orders or in chest shops. Two players can also swap items in a trade window
- Mark out land with a golden shovel and buy it. You can rent it out or sell it, and BlueMap shows it on the map
- Pay, land prices and fees can move a little towards your targets each day. Changes are recorded and can be undone
- See your money, the market and your land in a browser. You get in with a link from `/web`, so there are no passwords
- Several servers can share the same money and land
- Balances can be brought over from another economy plugin

## Getting started

1. Put `BallastEconomy-Paper.jar` in `plugins/` and start the server. You do not need to set up a database.
2. In `plugins/BallastEconomy/config.yml`, set the currency and `balance.hourly-income` (what someone at level 1 earns in an hour of work).
3. Run `/ballast reload`.

If you used another economy plugin before, `/ballast import <plugin>` shows what would be brought over. Add `confirm` at the end to do it.

## Commands

| Command | |
|---|---|
| `/balance`, `/pay`, `/baltop` | Your money, paying others, the richest players |
| `/jobs` | Jobs and quests |
| `/ah`, `/auction`, `/orders` | The market, auctions, buy orders |
| `/mail` | Pick up items that arrived for you |
| `/shop`, `/trade <player>` | Chest shops, trading with another player |
| `/land` | Land |
| `/web` | A link to the web pages |
| `/ballast` | Change balances, adjust prices and more (admins) |

All commands, permissions and settings are in the [README](https://github.com/AxAce67/BallastEconomy#readme).

## Requirements

- Paper 1.21.8 or newer, or a fork such as Purpur. It does not run on Spigot or Folia
- Java 21 or newer
- Optional: Vault / VaultUnlocked (so other plugins can use the money), PlaceholderAPI, BlueMap, MySQL / PostgreSQL, Redis, Velocity
- Messages are in English and Japanese, for each player
- Downloads the Japanese item names from Mojang once per Minecraft version (about 1 MB), for the web pages, Discord and market search. To turn it off, set `market.japanese-names: false`
- Sends anonymous usage statistics (server version, number of players and the like) to [bStats](https://bstats.org). To turn it off, set `enabled: false` in `plugins/bStats/config.yml` (on Velocity, `enabled=false` in `config.txt`)

This is a beta. If something is wrong, please report it on [GitHub](https://github.com/AxAce67/BallastEconomy/issues).
