<div align="center">

<img src=".github/icon.png" width="96" height="96" alt="">

# Ballast Economy

Economy, jobs, trading and land for Minecraft servers (Paper / Purpur), kept in balance on its own

[![build](https://img.shields.io/github/actions/workflow/status/AxAce67/BallastEconomy/ci.yml?branch=main&label=build)](https://github.com/AxAce67/BallastEconomy/actions/workflows/ci.yml) [![license](https://img.shields.io/github/license/AxAce67/BallastEconomy)](LICENSE)<br>
![Minecraft](https://img.shields.io/badge/Minecraft-1.21.8%2B-62B47A) ![server](https://img.shields.io/badge/server-Paper%20%7C%20Purpur%20%7C%20Velocity-1E88E5) ![Java](https://img.shields.io/badge/Java-21%2B-E76F00)

**English** | [日本語](README.ja.md)

</div>

One plugin for a server's whole economy: money, jobs that pay for playing, a market, auctions, buy orders,
chest shops, face-to-face trades and land to buy and rent out. You set a few targets (how much an hour of
work should earn, what land should cost), and everything else is worked out from them. Ballast then
measures what players really earn and how prices move, and tells you, or keeps it on target itself.

- **Money**: `/pay`, `/baltop`, a full history of every change, and Vault for other plugins
- **Jobs**: 13 jobs (mining, farming, fishing, building, brewing, …), levels, daily and weekly quests, and pay events
- **Trading**: a market (`/ah`), auctions, buy orders, a mailbox for items, chest shops, and a two-player trade window
- **Land**: claim with a golden shovel, roles and flags, weekly tax, selling land and renting out plots, shown on BlueMap
- **Keeps itself balanced**: pay, land prices and fees can follow the targets a little each day; every change is logged and can be rolled back
- **Web pages**: balance, history, market (buy, list, take down), land and quests for players; tuning and a price index for admins
- **Several servers**: one economy over many servers with PostgreSQL or MySQL, and Redis or Velocity to pass news in tens of milliseconds
- **More**: PlaceholderAPI, Discord notifications, money lost on death (optional), import from another economy plugin
- English and Japanese, per player

## Requirements

- Paper 1.21.8 or newer, or a fork such as Purpur. Tested with bots on 1.21.8 and 26.1.2, and started on 26.3 and 26.4. Spigot and Folia are not supported.
- Java 21 or newer
- Optional: Vault or VaultUnlocked, PlaceholderAPI, BlueMap, MySQL / PostgreSQL, Redis, Velocity

## Getting started

1. Put `BallastEconomy-Paper.jar` in `plugins/` and start the server. Money is kept in SQLite; there is nothing to set up.
2. In `plugins/BallastEconomy/config.yml`, set the currency and `balance.hourly-income` (what an hour of work at
   level 1 should earn). Job pay, land prices, land tax and quest rewards follow from it.
3. `/ballast reload`.

If another economy plugin was in use, `/ballast import <plugin>` shows what would be brought over through Vault,
and `/ballast import <plugin> confirm` brings it.

## Commands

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
| `/shop` (`create <price> [amount] [sell\|buy]`, `remove`, `list`, `find`) | `ballast.shop` | Chest shops |
| `/trade <player>` (`accept`, `deny`) | `ballast.trade` | Trade face to face |
| `/land` (`claim`, `info`, `list`, `show`, `trust`, `ban`, `tax`, `sell`, `market`, `buy`, `plot`, `rent`, `abandon`) | `ballast.land` | Land |
| `/web` (`logout`) | `ballast.web` | A sign-in link for the web pages |
| `/ballast give\|take\|set <player> <amount>` | `ballast.admin` | Change a balance |
| `/ballast history <player>` | `ballast.admin` | Anyone's history |
| `/ballast tune` (`auto`, `fix`, `set`, `run`, `log`, `versions`, `rollback`, `money`) | `ballast.admin` | Keeping the economy on target |
| `/ballast boost <×> <minutes> [job]`, `/ballast boost stop` | `ballast.admin` | Pay events |
| `/ballast import [plugin] [confirm]` | `ballast.admin` | Bring balances over from another economy plugin |
| `/ballast discord test`, `/ballast reload` | `ballast.admin` | |
| `/land admin`, `/land collect`, `/land bypass` | `ballast.land.admin` | Server-run areas, tax now, pass through protection |

Every player permission is granted to everyone; `ballast.admin` and `ballast.land.admin` to operators.
`ballast.death.keep` loses no money on death (nobody has it by default).

## Keeping the economy balanced

Pay and prices start where the targets put them. Every day Ballast measures, over the last 14 days, what each job
really pays per hour, how much land costs against income, and how fast prices on the market rise (a price index).
`/ballast tune` shows how far each value is from its target.

- **Manual (default)**: nothing changes on its own. Admins are told when something is more than 15% off.
- **`/ballast tune auto`**: the rules move pay, land prices and fees a little each day, at most 5%, within the
  limits in `config.yml`. Fees go up when prices rise too fast, which takes money out of the economy.
- **`/ballast tune fix`** stops and keeps the current values. Every change is a version: `/ballast tune versions`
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

## Integrations

- **Vault / VaultUnlocked**: other plugins pay and charge through Ballast; each change is recorded with the plugin's name
- **PlaceholderAPI**: `%ballast_balance%`, `%ballast_rank%`, `%ballast_top_1_name%`, job levels and more, answered
  from memory so scoreboards cost nothing. The list: [docs/placeholders.md](docs/placeholders.md) (Japanese)
- **BlueMap**: land is drawn on the map
- **Discord**: big payments and sales, auctions, land deals and pay events through a webhook; the daily tuning and
  price moves to a second one for admins. `/ballast discord test` checks the setup.

## Configuration

Everything is in [config.yml](paper/src/main/resources/config.yml), with a comment on every setting, and jobs in
[jobs.yml](paper/src/main/resources/jobs.yml). To change messages, create
`plugins/BallastEconomy/lang/en.properties` (or `ja`) with only the keys you want to change.

## How it stays safe

- Money is whole numbers in the database, and every change is one transaction with its record. Two servers
  spending the same balance at the same time cannot both succeed.
- Items for sale are held by the plugin until they are sold or come back, and go to the mailbox when the player
  is away, so nothing is lost or duplicated.
- Tested with bots on real servers: every command above, and a load test of 60 players making 17,745 payments
  across two servers in a minute, with the total money unchanged to the last coin.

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
