<div align="center">

<img src=".github/icon.png" width="96" height="96" alt="">

# Ballast Economy

Adds money, jobs, trading and land, and keeps prices in balance by itself (Minecraft plugin, Paper / Purpur)

[![build](https://img.shields.io/github/actions/workflow/status/AxAce67/BallastEconomy/ci.yml?branch=main&label=build)](https://github.com/AxAce67/BallastEconomy/actions/workflows/ci.yml) [![release](https://img.shields.io/github/v/release/AxAce67/BallastEconomy?include_prereleases&label=release)](https://github.com/AxAce67/BallastEconomy/releases) [![license](https://img.shields.io/github/license/AxAce67/BallastEconomy)](LICENSE)<br>
![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1%2B-62B47A) ![server](https://img.shields.io/badge/server-Paper%20%7C%20Purpur%20%7C%20Velocity-1E88E5) ![Java](https://img.shields.io/badge/Java-21%2B-E76F00)

**English** | [日本語](README.ja.md)

</div>

Download: [CraftShelf](https://shelf.aki.sh/en/p/ballast-economy) · [GitHub Releases](https://github.com/AxAce67/BallastEconomy/releases)

One plugin for money, jobs, trading and land.

You only set targets, such as how much an hour of work should earn. Job pay and land prices are worked out from them. After that, the plugin measures every day what players really earn and how prices move, and tells you when something drifts from its target. It can also correct things by itself.

<img src=".github/images/en/market.jpg" width="100%" alt="The market">

## Features

- Send money with `/pay` and see the richest players with `/baltop`. Every change is recorded
- Playing earns money in 13 jobs, such as mining, farming, fishing, building and brewing. There are levels, and daily and weekly quests
- Buy and sell items on a market (`/ah`), in auctions, with buy orders or in chest shops. Two players can also swap items in a trade window
- Mark out land with a golden shovel and buy it. You can rent it out or sell it, and it shows on the FeatherMap or BlueMap web map
- Pay, land prices and fees can move a little towards your targets each day. Changes are recorded and can be undone
- See your money, the market and your land in a browser. You get in with a link from `/web`, so there are no passwords
- Several servers can share the same money and land
- Balances can be brought over from another economy plugin

## Getting started

1. Put `BallastEconomy-Paper.jar` in `plugins/` and start the server. You do not need to set up a database.
2. In `plugins/BallastEconomy/config.yml`, set the currency and `balance.hourly-income` (what someone at level 1 earns in an hour of work).
3. Run `/ballast reload`.

If you used another economy plugin before, `/ballast import <plugin>` shows what would be brought over. Add `confirm` at the end to do it.

## Commands and permissions

| Command | Permission | |
|---|---|---|
| `/balance [player]` (`/bal`, `/money`) | `ballast.balance` (`.others`) | Balance |
| `/pay <player> <amount>` | `ballast.pay` | Pay a player |
| `/baltop` | `ballast.top` | The richest players |
| `/jobs` (`join`, `leave`, `quests`, `top`) | `ballast.jobs` | Jobs, levels and quests |
| `/ah` (`sell <price> [amount]`, `price`, `mine`) | `ballast.market` | The market |
| `/auction` (`start <price> [hours]`, `bid <id> <amount>`, `mine`) | `ballast.market` | Auctions |
| `/orders` (`place <price> <quantity>`, `mine`) | `ballast.market` | Buy orders |
| `/mail` | `ballast.market` | Items waiting for you |
| `/shop` (`create <price> [amount] [sell\|buy]`, `remove`, `map`, `list`, `find`) | `ballast.shop` | Chest shops |
| `/trade <player>` (`accept`, `deny`) | `ballast.trade` | Trade face to face |
| `/land` (`claim`, `info`, `list`, `show`, `trust`, `ban`, `tax`, `sell`, `market`, `buy`, `plot`, `rent`, `abandon`) | `ballast.land` | Land |
| `/web` (`logout`) | `ballast.web` | A sign-in link for the web pages |
| `/ballast help [topic]` | everyone | The commands you may use |
| `/ballast give\|take\|set <player> <amount>` | `ballast.admin` | Change a balance |
| `/ballast history <player>` | `ballast.admin` | Anyone's history |
| `/ballast tune` (`auto`, `fix`, `set`, `run`, `log`, `versions`, `rollback`, `money`) | `ballast.admin` | Keeping the economy on target |
| `/ballast boost <×> <minutes> [job]`, `/ballast boost stop` | `ballast.admin` | Pay events |
| `/ballast import [plugin] [confirm]` | `ballast.admin` | Bring balances over from another economy plugin |
| `/ballast discord test`, `/ballast reload` | `ballast.admin` | |
| `/land admin`, `/land collect`, `/land bypass` | `ballast.land.admin` | Server-run areas, tax now, pass through protection |

Every player permission is granted to everyone; `ballast.admin` and `ballast.land.admin` to operators.
`ballast.death.keep` loses no money on death (nobody has it by default).

## Configuration

Everything is in [config.yml](paper/src/main/resources/config.yml), with a comment on every setting, and jobs in
[jobs.yml](paper/src/main/resources/jobs.yml). To change messages, create
`plugins/BallastEconomy/lang/en.properties` (or `ja`) with only the keys you want to change.

## Keeping prices steady

Pay and prices start where the targets put them. Every day Ballast measures, over the last 14 days, what each job
really pays per hour, how much land costs against income, and how fast prices on the market rise (a price index).
`/ballast tune` shows how far each value is from its target.

- Manual (default): nothing changes on its own. Admins are told when something is more than 15% off.
- `/ballast tune auto`: the rules move pay, land prices and fees a little each day, at most 5%, within the
  limits in `config.yml`. Fees go up when prices rise too fast, which takes money out of the economy.
- `/ballast tune fix` stops and keeps the current values. Every change is a version: `/ballast tune versions`
  and `/ballast tune rollback <version>`.

## Web pages

Turn on `web.enabled`. Players run `/web` in game and open the link; there are no passwords.
Players see their balance, history, the market (buy, list from the mailbox, take down), land and quests.
Admins also see the tuning readings, the price index, and can switch tuning mode or roll back.

The pages listen on `127.0.0.1:8130`. To share them, put a reverse proxy with HTTPS in front:
[docs/https.md](docs/https.md) (Japanese).

## Several servers

Use PostgreSQL (or MySQL) for `storage` with the same settings on every server, give each a `server-name`, and
set a Redis host under `messaging` (or put `BallastEconomy-Velocity.jar` on the proxy). Balances, the market,
auctions, orders, mail, jobs and land are shared; a payment on one server shows on another in about 50 ms.
Setup and how to check it: [docs/multi-server.md](docs/multi-server.md) (Japanese).

## Working with other plugins

- Vault / VaultUnlocked: other plugins pay and charge through Ballast; each change is recorded with the plugin's name
- PlaceholderAPI: `%ballast_balance%`, `%ballast_rank%`, `%ballast_top_1_name%`, job levels and more, answered
  from memory so scoreboards cost nothing. The list: [docs/placeholders.md](docs/placeholders.md) (Japanese)
- FeatherMap, BlueMap: land is drawn on the map, and the chest shops whose owners chose it with `/shop map`.
  `shops.map: false` keeps every shop off the map
- Discord: big payments and sales, auctions, land deals and pay events through a webhook; the daily tuning and
  price moves to a second one for admins. `/ballast discord test` checks the setup.

## How money and items stay safe

- Money is whole numbers in the database, and every change is one transaction with its record. Two servers
  spending the same balance at the same time cannot both succeed.
- Items for sale are held by the plugin until they are sold or come back, and go to the mailbox when the player
  is away, so nothing is lost or duplicated.
- Tested with bots on real servers: every command above, and a load test of 60 players making 17,745 payments
  across two servers in a minute, with the total money unchanged to the last coin.

## Requirements

- Paper 1.21.1 or newer, or a fork such as Purpur. It does not run on Spigot or Folia
- Input screens need 1.21.7. On older versions, chest menus open instead, and prices and names are typed in the chat (nobody else sees them)
- Java 21 or newer
- Optional: Vault / VaultUnlocked (so other plugins can use the money), PlaceholderAPI, FeatherMap, BlueMap, MySQL / PostgreSQL, Redis, Velocity
- Messages are in English and Japanese, for each player
- Downloads the Japanese item names from Mojang once per Minecraft version (about 1 MB), for the web pages, Discord and market search. To turn it off, set `market.japanese-names: false`
- Sends anonymous usage statistics (server version, number of players and the like) to [bStats](https://bstats.org). To turn it off, set `enabled: false` in `plugins/bStats/config.yml` (on Velocity, `enabled=false` in `config.txt`)
- Asks [CraftShelf](https://shelf.aki.sh) twice a day whether a new version is out. It sends only the versions of this plugin and of Minecraft. To turn it off, set `update-check: false` in `config.yml`

## Building

```bash
./gradlew build      # jars in paper/build/libs and velocity/build/libs, runs the unit tests
# Unit tests against PostgreSQL and MySQL as well:
BALLAST_TEST_POSTGRES=postgresql://user:pass@host:5432/db BALLAST_TEST_MYSQL=mysql://user:pass@host:3306/db ./gradlew build
```

Bot tests on a real server are in [e2e/](e2e/README.md). The design and the reasons behind it:
[docs/design.md](docs/design.md) (Japanese).

## License

[MIT](LICENSE)
