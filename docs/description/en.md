Earn money mining, then spend it on tools from another player or land for a house. Set a target hourly income for your server and Ballast Economy uses it to calculate job payouts and land prices.

## Earning and spending money

### Choose a job

![The jobs menu](https://shelf.aki.sh/media/5c993136f72a310523d193716ae37af5231b08b530687736b007ee143245ae24)

Open `/jobs` and select mining to earn money for breaking ore blocks. The menu lists 13 jobs, including farming and fishing, with examples of what pays and an estimate of earnings per hour.

### List an item for sale

![Listing eight diamonds and checking your listings](../images/sell.gif)

Hold a stack of eight diamonds and run `/ah sell 800`. The price is 800 for the whole stack, or 100 per diamond. Open `/ah mine` to check the listing and click it to review the withdrawal prompt.

### Other ways to trade

Put an item up for auction or post a buy order for something you need. If you already have a trading partner, use the trade window to check both offers before you swap.

### Sell diamonds four at a time

![A stocked chest becomes a shop with a price of 100 per bundle](../images/shop.gif)

Hold a diamond, aim at a chest stocked with diamonds and run `/shop create 100 4 sell`. The price is 100 for all four diamonds. Sneak and right-click your own shop to see the price a customer sees.

### Follow the prices

![The price of an item over time](https://shelf.aki.sh/media/2a9ad015525192bc23852d2eabd70b82cb27e779bc57d41205132fe0b8803895)

The market shows how the price of an item has moved.

### Check the daily tax before buying land

![Selecting opposite corners and buying a 16 by 17 plot](../images/land.gif)

Mark opposite corners with a golden shovel, or stand at each corner and run `/land pos1` and `/land pos2` in turn. Use `/land claim` to check the purchase price and daily tax before you buy.

### Is anyone buying diamonds?

Before listing your stack, open `/orders`. If another player has already posted a buy order, you can check the price and quantity they want and fill it directly.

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
