# Changelog

All notable changes to this project are documented here. Versions follow
[Semantic Versioning](https://semver.org/).

## 0.3.3 - 2026-12-30

### Fixed

- Included the bStats license in the Paper and Velocity jars

## 0.3.2 - 2026-12-30

### Fixed

- A failed notification could return an item to the seller after the market had already listed it
- A server shutdown during a trade could return items even though the payment had gone through
- A restart while collecting mail could deliver an item twice or leave it undelivered

## 0.3.1 - 2026-12-25

### Fixed

- On versions without dialogs (before 1.21.7), `/ballast reload` did not change the language of the forms

## 0.3.0 - 2026-12-25

### Added

- Admins and the console are told when a new version is out, with a link to what changed. `update-check: false` turns that off

## 0.2.1 - 2026-12-25

### Changed

- `/ballast reload` applies the settings of the web pages too, without a restart

### Fixed

- `/web` gave a link that did not open when the web pages were off
- `/ballast reload` with a mistake in `config.yml` put every setting back to its default

## 0.2.0 - 2026-12-24

### Changed

- New look for the chat: a mark shows whether something worked, and what to do next can be clicked
- `/ballast help` lists the commands by topic, and only those you may use

### Fixed

- `/ballast tune` said there were not enough sales when it was the price history that was still too short

## 0.1.7 - 2026-12-24

### Added

- Works on Paper 1.21.1 to 1.21.7 too
- Before 1.21.7, forms open as chest menus, and prices and names are typed in the chat, unseen by others

## 0.1.6 - 2026-12-24

### Added

- Land is shown on [FeatherMap](https://github.com/AxAce67/FeatherMap) too, as on BlueMap; `land.feathermap: false` turns that off
- Chest shops can be shown on the web map. Owners choose it for each shop, with `/shop map` or when opening it
- `shops.map: false` keeps all shops off the map

## 0.1.5 - 2026-12-23

### Changed

- Time the server was stopped (an hour or more) no longer counts for land tax and rents
- Only the owner can make land bigger or smaller; managers could do it with the owner's money

### Fixed

- After selling land, a menu that was still open could change the buyer's settings, and a tax form pay tax with the buyer's money
- Giving up land while someone rented a plot of it at the same moment removed the plot they had paid for
- Players put outside land could land in the void or on the Nether's roof
- Changes to roles were undone on this server until a restart when land was resized meanwhile

## 0.1.4 - 2026-12-23

### Fixed

- Sand, red sand and gravel placed in the air paid the digger job again after they fell
- On Minecraft 1.21.9 and newer, strangers could take items from shelves on someone's land
- On Minecraft 1.21.9 and newer, copper golems from outside carried items off someone's land
- A wither could destroy chest shops

## 0.1.3 - 2026-12-23

### Added

- Item names on the web pages and in Discord posts can be Japanese, and the market can be searched by Japanese names
- The Japanese names are downloaded from Mojang (about 1 MB, once per Minecraft version); `market.japanese-names: false` turns that off

### Changed

- Messages, the price chart and `/ballast history` name items in the language of your game

## 0.1.2 - 2026-12-23

### Fixed

- The jobs menu showed names such as `*_log` instead of logs and pickaxes

## 0.1.1 - 2026-12-23

### Added

- Sends anonymous usage statistics to bStats; turn it off in `plugins/bStats/config.yml` (on Velocity, `config.txt`)

### Fixed

- Reconnecting while still online could put jobs back to level 1
- Items that were bought or claimed could be lost when the server stopped at that moment
- Job pay and quest rewards were lost when the database did not take them
- Items this server can't read were lost from the mailbox, or kept the market from opening
- Giving up land that had just been sold could leave it unprotected
- Chest shops worked on the chest as it was before the payment
- One broken auction, order, listing or land tax stopped all the others
- A trade whose payment failed stayed open after someone had closed it

## 0.1.0 - 2026-12-10

First version: money, jobs, trading and land in one plugin, which also watches over the prices.
