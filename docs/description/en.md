One plugin for money, jobs, trading and land.

You only set targets, such as how much an hour of work should earn. Job pay and land prices are worked out from them. After that, the plugin measures every day what players really earn and how prices move, and tells you when something drifts from its target. It can also correct things by itself.

## How it plays

### Earn money with jobs

![The jobs menu](https://shelf.aki.sh/media/5c993136f72a310523d193716ae37af5231b08b530687736b007ee143245ae24)

Playing earns money in 13 jobs, such as mining, farming, fishing, building and brewing. There are levels, and daily and weekly quests.

### Buy and sell

![Auctions](https://shelf.aki.sh/media/f141ffc75f65b4d0f5db1621501ca8ce24092951ee5f1b35ca261bfeacd5f483)

Buy and sell items on a market (`/ah`), in auctions or with buy orders. Two players can also swap items in a trade window.

### Open a chest shop

![Chest shops](https://shelf.aki.sh/media/b4dc785355e21f1dbdbbdee50a82e201f94401175fdb6236246c31cd78c0f4d2)

Turn a chest into a shop of your own. It can sell to other players or buy from them.

### Follow the prices

![The price of an item over time](https://shelf.aki.sh/media/2a9ad015525192bc23852d2eabd70b82cb27e779bc57d41205132fe0b8803895)

The market shows how the price of an item has moved.

### Buy land

![The land menu](https://shelf.aki.sh/media/174884fcb64e5a854fefaf90e50b4de4f637e1cc19c6502f7a87e9afc1f452aa)

Mark out land with a golden shovel and buy it. You can rent it out or sell it, and it shows on the FeatherMap or BlueMap web map.

## Features

### Money

- Send money with `/pay` and see the richest players with `/baltop`
- Every change is recorded

### Keeping prices in balance

- Pay, land prices and fees can move a little towards your targets each day
- Changes are recorded and can be undone

### In the browser

- See your money, the market and your land
- You get in with a link from `/web`, so there are no passwords

### More servers, or a new start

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
| `/ballast help` | The commands you may use |
| `/ballast` | Change balances, adjust prices and more (admins) |

All commands, permissions and settings are in the [README](https://github.com/AxAce67/BallastEconomy#readme).

## Troubleshooting

### Other plugins cannot use the money

Install Vault and restart the server. When the console says `Other plugins can use the money through Vault.`, they are connected. If another plugin also handles money, bring its balances over with `/ballast import`, then remove it.

### I work but get no money

Join a job with `/jobs` first. Even then, you are not paid when you:

- play in creative mode
- break a block that a player placed
- harvest a crop that is not fully grown
- kill a mob that came from a spawner

### An item I listed or bought is gone

Look in the mailbox, `/mail`. Items that did not sell, and items that arrived while you were away, wait there.

### I cannot buy land

By default, land has to be at least 5 blocks wide and at most 40000 blocks in area, with up to 5 pieces per player. It has to be 5 blocks away from other players' land. All of this can be changed under `land` in the settings.

### The web page does not open

It is off by default. Set `web.enabled` to `true` and run `/ballast reload`.

At first it can only be opened on the server's own computer. How to share it with players is explained on [GitHub](https://github.com/AxAce67/BallastEconomy/blob/main/docs/https.md).

## Requirements

- Paper 1.21.1 or newer, or a fork such as Purpur. It does not run on Spigot or Folia
- Input screens need 1.21.7. On older versions, chest menus open instead, and prices and names are typed in the chat (nobody else sees them)
- Java 21 or newer
- Optional: Vault / VaultUnlocked (so other plugins can use the money), PlaceholderAPI, FeatherMap, BlueMap, MySQL / PostgreSQL, Redis, Velocity
- Messages are in English and Japanese, for each player

### Connections to other sites

- Downloads the Japanese item names from Mojang once per Minecraft version (about 1 MB), for the web pages, Discord and market search. To turn it off, set `market.japanese-names: false`
- Sends anonymous usage statistics (server version, number of players and the like) to [bStats](https://bstats.org). To turn it off, set `enabled: false` in `plugins/bStats/config.yml` (on Velocity, `enabled=false` in `config.txt`)
- Asks [CraftShelf](https://shelf.aki.sh) twice a day whether a new version is out. It sends only the versions of this plugin and of Minecraft. To turn it off, set `update-check: false` in `config.yml`

This is a beta. If something is wrong, please report it on [GitHub](https://github.com/AxAce67/BallastEconomy/issues).
