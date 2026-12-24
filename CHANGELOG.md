# Changelog

All notable changes to this project are documented here. Versions follow
[Semantic Versioning](https://semver.org/).

## 0.2.1 - 2026-12-25

- `/ballast reload` applies the settings of the web pages too: they start, stop or move to another port without a restart
- Fixed: `/web` gave a link that did not open when the web pages were off
- Fixed: `/ballast reload` with a mistake in `config.yml` put every setting back to its default. Now the settings stay as they were, and the console says where the mistake is

## 0.2.0 - 2026-12-24

- New look for the chat: a mark shows at a glance whether something worked, lists are easier to read, and what to do next can be clicked (`[Take it]`, `[Buy]`, `[See them]`)
- `/ballast help` lists the commands by topic: money, jobs, market, shops, land and more. Everyone sees only what they may use, and commands and topics can be clicked
- Fixed: `/ballast tune` said there were not enough sales when it was the price history that was still too short

## 0.1.7 - 2026-12-24

- Works on Paper 1.21.1 to 1.21.7 too. Before 1.21.7 plugins cannot use input screens, so forms open as chest menus there, and prices and names are typed in the chat, unseen by others

## 0.1.6 - 2026-12-24

- Land is shown on FeatherMap too, as on BlueMap (`land.feathermap`)
- Chest shops can be shown on the web map. Owners choose it for each shop, with `/shop map` or when opening it; shops are not shown unless they do. `shops.map: false` turns this off for the whole server

## 0.1.5 - 2026-12-23

- Time the server was stopped (an hour or more) no longer counts for land tax and rents. Before, land could be let go soon after a long stop. Stops are measured from this version on
- Fixed: after selling land, a menu that was still open could change the buyer's settings, and a tax form pay tax with the buyer's money
- Fixed: giving up land while someone rented a plot of it at the same moment removed the plot they had paid for
- Fixed: managers could make land bigger or smaller with the owner's money; now only the owner can
- Fixed: players put outside land could land in the void or on the Nether's roof
- Fixed: changes to roles were undone on this server until a restart when land was resized meanwhile

## 0.1.4 - 2026-12-23

- Fixed: sand, red sand and gravel placed in the air paid the digger job again after they fell
- Fixed: on Minecraft 1.21.9 and newer, strangers could take items from shelves on someone's land
- Fixed: on Minecraft 1.21.9 and newer, copper golems from outside carried items off someone's land
- Fixed: a wither could destroy chest shops

## 0.1.3 - 2026-12-23

- Messages, the price chart and `/ballast history` name items in the language of your game instead of always in English
- Item names on the web pages and in Discord posts can be Japanese, and the market can be searched by Japanese names. The names are downloaded from Mojang once (about 1 MB); turn it off with `market.japanese-names: false`

## 0.1.2 - 2026-12-23

- The jobs menu names groups such as logs and pickaxes instead of showing `*_log`

## 0.1.1 - 2026-12-23

- Sends anonymous usage statistics to bStats; turn it off in `plugins/bStats/config.yml` (on Velocity, `config.txt`)
- Fixed: reconnecting while still online could put jobs back to level 1; jobs now load again if loading failed
- Fixed: items that were bought or claimed could be lost when the server stopped at that moment
- Fixed: job pay and quest rewards were lost when the database did not take them; they are tried again
- Fixed: items this server can't read were lost from the mailbox, or kept the market from opening
- Fixed: giving up land that had just been sold could leave it unprotected
- Fixed: chest shops worked on the chest as it was before the payment
- Fixed: one broken auction, order, listing or land tax stopped all the others
- Fixed: a trade whose payment failed stayed open after someone had closed it

## 0.1.0 - 2026-12-10

First version.
