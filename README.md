# EconomyMod (Fabric, Minecraft 26.3)

A **server-side only** mod (vanilla clients can join without installing it) that runs the server economy:
player shops, global shops managed by admins, an auction house and player-to-player trades, all with GUIs.

**Requirements** (`mods/` folder): Fabric Loader ≥ 0.20.1, Fabric API, **Savs Common Economy** (provides the currency through
Patbox's Common Economy API). **LuckPerms** is recommended for permissions and limits.

Build: `./gradlew build` → `build/libs/economymod-1.0.1.jar`.
The SQLite driver is bundled in the jar; the Common Economy API and fabric-permissions-api are **not** (Savs and LuckPerms provide them).

## Commands

| Command | Description |
|---|---|
| `/market` | hub: balance, shops, server shop, auctions, collection box |
| `/shops [player]` | browse player shops (or one player's shops) |
| `/playershop` (alias `/pshop`) | your shops (My shops) |
| `/playershop create <name>` · `manage [name]` · `delete <name>` · `open <player>` | shop management |
| `/servershop` | server shops |
| `/servershop open <id>` · `create <id> [name]` · `edit <id>` · `delete <id>` | server shop management (admin) |
| `/servershop add <id> <amount> <buy> <sell>` | adds the item in your hand (`-` or `0` disables buying/selling) |
| `/servershop set <id> <item> <amount> <buy> <sell>` | adds an item by id, or updates its prices if already listed; works from the console (e.g. `servershop set ores minecraft:diamond 1 1200 400`) |
| `/servershop icon <id> <item>` | sets the icon shown in the shop list (console too) |
| `/ah` (alias `/auction`) | auction house |
| `/ah sell` · `/ah sell <price> <duration> [quantity]` | creates an auction (GUI, or quick with the item in hand; durations `30m`, `2h`, `1d12h`) |
| `/ah view <id>` · `bid <id> <amount>` · `mine` · `cancel <id>` | details, bid, your auctions, cancellation |
| `/trade [player]` · `accept [player]` · `deny [player]` · `cancel` | direct exchange of items and money between two players |
| `/collect` | collection box: items waiting to be collected |
| `/economymod reload` · `log [player]` · `check` | reload the config, transaction log, diagnostics (currency, items, database) |
| `/economymod leaderboard` | writes the website leaderboard file right away |

`/shop`, `/sell` and `/worth` are left to Savs Common Economy, which uses them for its chest shops.

## Sections

### Player shops
- `/playershop` → your shops: create (name typed in chat), manage, delete (Shift + right-click).
- **Management** (`/playershop manage [name]`): click an item in your inventory → editor with items per lot and price →
  the listing is created **with 0 stock**. Stock is added **afterwards**: left-click the listing to restock it
  with the identical items in your inventory.
  On listings: left-click = restock, right-click = take back a stack, Shift + left = edit, Q = move, Shift + right = remove.
  Buttons to rename (Rename), change the icon (Change icon, then click an item in your inventory), preview the shop, delete it.
- **Buying** (`/shops [player]`): left-click = 1 lot, Shift + left = about a stack, right-click = quantity typed in chat.
  The proceeds go to the owner immediately, even when offline. Items that don't fit in the inventory go to the collection box.
- Items are compared with all their components (enchantments, name, durability...): you get exactly what you see.

### Server shops (admin)
- `/servershop` → categories; click to open one. Left-click = buy, Shift + left = buy a stack,
  right-click = sell one lot, Shift + right = sell everything. Infinite stock.
- Admins: **Edit mode** button (or `/servershop edit <id>`): click an item in your inventory → editor with
  quantity, buy price and sell price (0 = disabled). On items: click = edit, Q / Shift + left = move,
  Shift + right = remove. Rename, icon and deletion from the bottom bar.
- **Ready-made price list**: [`scripts/import-shop-prices.sh`](scripts/import-shop-prices.sh) creates 4 shops (ores, blocks,
  farming, mobs) with 93 items. Sell prices are the median of four public price lists (EssentialsX, queengooborg, Roukaysa,
  finndo77); buy price = sell × `BUY_MULT` (default 3). Storage blocks are exactly 9× their item, so no buy-craft-sell loop
  makes a profit. Running it again only updates the prices.
  ```
  SERVER_DIR=/path/to/server ./scripts/import-shop-prices.sh rcon      # needs mcrcon and enable-rcon=true
  ./scripts/import-shop-prices.sh screen minecraft                     # or: tmux <target>, print
  ```

### Auctions
- `/ah` → Auction house (filters: all / mine / my bids; sort by ending time, newest, price). Timers update every second.
- **Creation** (`/ah sell` or the "Create an auction" button): click an item in your inventory (click = that stack, Shift = all
  identical items, repeated right-click = add up), quantity, starting price (± buttons, Shift = ×100, or an exact amount in chat)
  and duration.
- The items are held by the mod. Every bid withdraws the money immediately; an outbid player is refunded at once.
  Anti-snipe: a bid in the last `auctionAntiSnipeSeconds` extends the auction.
- When the auction ends: the winner finds the items in the collection box, the seller receives the money minus `auctionTaxPercent`.
  With no bids the items go back to the seller. The seller can cancel only while there are no bids (moderators always, with a refund).

### Player-to-player trades
- `/trade <player>` sends a request (it expires after `tradeRequestTimeoutSeconds`); the other player gets **Accept** /
  **Decline** buttons in chat (`/trade accept [player]`, `/trade deny [player]`). `/trade` with no arguments opens the list of
  online players (also available from the "Trade with a player" button in `/market`). `/trade cancel` withdraws the request or
  cancels the trade. If two players send each other a request, the trade starts right away.
- **GUI**: your offer on the left (20 slots), the other player's on the right. Click an item in your inventory = offer the stack
  (right-click = one item at a time); click one of your offered items = take it back. Gold ingot = money offered
  (left-click = type the amount in chat, right-click = reset to zero).
- **Confirmation**: both players press "Click when ready"; a `tradeCountdownSeconds` countdown starts and then everything is
  exchanged at once. **Any change to either offer resets both confirmations** (anti-scam).
- Closing the GUI, disconnecting, dying or the server stopping cancels the trade: items go back to their owner
  (or to the collection box if they're offline or their inventory is full).
- Offered items are held in the database (`trade_escrow`): after a crash they are returned to the collection box at startup.
  Money is only withdrawn when the trade completes. Every trade is logged (`TRADE_ITEM`, `TRADE_MONEY` in `/economymod log`).

### Collection box
`/collect`: won or expired auctions, stock of deleted shops, purchases that didn't fit in the inventory. A reminder is shown on login.

## Permissions (LuckPerms)
If a node is not set, the listed fallback op level applies (configurable: 0 = everyone, 1‑4 = op, 5 = nobody).

| Node | Allows | Fallback |
|---|---|---|
| `economymod.market` | `/market`, `/collect` | everyone |
| `economymod.shop.use` | browsing and buying from player shops | everyone |
| `economymod.shop.create` | creating and managing your own shops | everyone |
| `economymod.shop.admin` | managing/deleting anyone's shops | op 3 |
| `economymod.adminshop.use` | buying/selling in server shops | everyone |
| `economymod.adminshop.manage` | creating and editing server shops | op 3 |
| `economymod.auction.use` | viewing auctions and bidding | everyone |
| `economymod.auction.sell` | creating auctions | everyone |
| `economymod.auction.admin` | cancelling any auction | op 3 |
| `economymod.trade` | trading with other players (`/trade`) | everyone |
| `economymod.admin` | `/economymod reload`, `/economymod log [player]`, `/economymod check`, `/economymod leaderboard` | op 3 |
| `economymod.bypass.shoplimit` | unlimited shops (100) and listings (225) | op 4 |
| `economymod.bypass.auctionlimit` | unlimited active auctions (100) | op 4 |

### Per-group / per-player limits
The number of shops, listings per shop and active auctions is set with LuckPerms meta:
```
/lp group default meta set economymod.max-shops 1
/lp group vip meta set economymod.max-shops 3
/lp group vip meta set economymod.max-listings 54
/lp user Steve meta set economymod.max-auctions 10
```
or with numeric nodes (the highest one set to `true` wins): `economymod.shops.<n>`, `economymod.listings.<n>`, `economymod.auctions.<n>`.
Priority: bypass node → meta → highest numeric node → config value (`maxShopsPerPlayer`, `maxListingsPerShop`, `maxAuctionsPerPlayer`).

## Configuration — `config/economymod.json`
Amounts are text (`"10"`, `"2.50"`), parsed by the currency itself. In game and in the config, decimals can be written
with a comma or a dot (`12,50` = `12.50`); avoid ambiguous thousands separators such as `1.000`.

| Key | Default | Description |
|---|---|---|
| `economyProvider`, `currency` | `savs_common_economy`, `savs_common_economy:dollar` | Common Economy API provider and currency |
| `maxShopsPerPlayer`, `maxListingsPerShop` | 1, 27 | base shop limits |
| `shopCreationCost` | `"0"` | cost of creating a shop |
| `shopTaxPercent` | 0 | tax on shop sales |
| `maxStockPerListing` | 100000 | maximum stock per listing |
| `maxAuctionsPerPlayer` | 3 | active auctions per player |
| `auctionDurationsMinutes` | 30 m … 3 d | durations selectable in the GUI |
| `auctionMin/MaxDurationMinutes` | 10, 10080 | duration limits (commands too) |
| `auctionMin/MaxStartPrice` | `"1"`, `"100000000"` | starting price limits |
| `auctionListingFee` | `"0"` | flat listing fee |
| `auctionTaxPercent` | 5 | cut taken from the auction proceeds |
| `auctionMinBidIncrementPercent`, `auctionMinBidIncrement` | 5, `"1"` | minimum bid increment (the greater of the two) |
| `auctionAntiSnipeSeconds` | 30 | anti-snipe extension (0 = off) |
| `auctionMaxQuantity` | 2304 | maximum items per auction |
| `auctionBroadcast` | true | announces new auctions in chat |
| `tradeRequestTimeoutSeconds`, `tradeCountdownSeconds` | 60, 3 | trade request expiry and final countdown |
| `tradeMaxDistance` | 0 | maximum distance to start a trade (0 = unlimited, across dimensions too) |
| `tradeRespectBlacklist` | true | applies `blacklistedItems` to trades too |
| `blacklistedItems` | bedrock, barrier, … | items that can't be sold or auctioned |
| `logTransactions`, `chatInputTimeoutSeconds` | true, 60 | transaction log and chat input timeout (type `cancel` to abort) |
| `leaderboardExportEnabled` | true | writes the richest players to a JSON file for the website |
| `leaderboardExportPath` | `web-data/leaderboard.json` | output file (relative paths start from the server folder) |
| `leaderboardExportIntervalSeconds`, `leaderboardSize` | 300, 10 | export interval (minimum 30) and number of players |
| `leaderboardExclude` | `[]` | player names left out of the leaderboard |
| `*PermissionLevel` | see the permissions table | fallback op levels |

`/economymod reload` reloads the file.

## Website leaderboard
Every `leaderboardExportIntervalSeconds` (and with `/economymod leaderboard`) the mod writes the richest players to
`leaderboardExportPath`:
```json
{ "updated": "2026-12-09T18:30:00Z",
  "players": [ { "name": "Steve", "uuid": "…", "balance": 1234.5, "formatted": "$1,234.50" } ] }
```
- Balances are read through the Common Economy API, so any Savs storage backend works (JSON, SQLite, MySQL).
- Players are those with a save file in `<world>/playerdata` and a known name (`usercache.json` or online).
- Balances are collected on the server thread; the file is written on a background thread to a `.tmp` file
  and then moved over the old one, so readers never see a half-written file. When sharing it with a Docker
  container, mount the **folder**, not the single file.

## Data storage — `<world>/economymod/economy.db` (SQLite)
- **Immediate, transactional writes**: every purchase, bid or change is saved right away (WAL). A server crash doesn't lose
  escrowed items or bids already paid, unlike data saved only at the world autosave.
- **Complete items**: ItemStacks are saved as binary NBT with all their components and the Minecraft DataVersion;
  after a game update they are converted with the vanilla DataFixer.
- **Money is never lost**: if a payment to a player fails, it is saved as a pending payment and retried when they log in.
- Tables: `player_shops`, `shop_listings`, `admin_shops`, `admin_shop_items`, `auctions` (history too), `collection`, `trade_escrow`,
  `pending_payments`, `transactions` (log viewable with `/economymod log`). The schema is versioned for migrations.
- Data is kept in memory and loaded at startup, so the GUIs don't query the database on every click.
