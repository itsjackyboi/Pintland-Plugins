# PintEcon

The Pintland Isles economy plugin. The **money supply is fixed**: Duckets are never created or destroyed, only moved between players, **town treasuries**, **shop tills** and the **Isles Reserve**. Money moves through NPC wages, road tolls / docking fees, shop trades and taxes. Each town's shops are hand-written as a **roster** and pushed into EconomyShopGUI, players reach them through **NPC shopkeepers**, and prices move with local and Isles-wide demand. Towns and shops can go **bankrupt**, which can trigger a canon event. Every movement is written to an audit ledger. A separate **GM dashboard** plugin shows all of it in a browser.

Paper 1.21.x, Java 21+.

**Status:** Tier 1 (treasuries, wages, tolls), Tier 2 (shop tax, rosters, shopkeepers), Tier 3a (fixed supply, tills, bankruptcy, dynamic pricing, GM dashboard) and **Tier 3b Parts 1–5** (account kinds, prosperity-linked restock, anti-farm caps, price modifiers, currency exchange, player-owned shops) are built and pass 101 automated tests, including exploit simulations. Tiers 1–3b Part 3 are tested in game; Parts 4–5 aren't yet. Shop tax is still 0 until `TaxCalculator.taxFor` is written (see Tier 3b). Tier 3b Part 6 (events, leaks, arbitrage tooling) is next.

## Dependencies

| Plugin | Needed for | If missing |
|---|---|---|
| **Vault** + an economy (Essentials) | everything | PintEcon disables itself with a clear console error |
| **Citizens** | NPC wages | wages are disabled, everything else works |
| **WorldGuard** + WorldEdit or FAWE | tolls | tolls are disabled, everything else works |
| **EconomyShopGUI-Premium** | shop tax, roster push, stock limits | Without ESGUI, tax and rosters are disabled. On the *free* edition everything works except stock, restock and sell limits, which are written but not enforced (warning on startup). |

Compiled against: Paper API 1.21.11, VaultAPI 1.7.1, WorldGuard 7.0.14, WorldEdit 7.3.15, Citizens 2.0.44, EconomyShopGUI-API 1.11.0. These are compile-time API versions. Newer plugin versions on the server are fine, because only long-stable calls are used.

## Build & install

1. `gradlew.bat build` (or `./gradlew build`). This runs all tests and produces two jars:
   - `build/libs/PintEcon-1.0.0.jar`, the economy
   - `dashboard/build/libs/PintEconDashboard-1.0.0.jar`, the GM dashboard (optional; needs PintEcon)
2. Put the jar(s) in `plugins/` and restart. Don't use `/reload` or PlugMan: PintEcon must load before every plugin that uses Vault, which only happens at startup.
3. On first start this is created: `plugins/PintEcon/config.yml` and `pintecon.db` (SQLite). `wages.yml` and `tolls.yml` appear the first time you add a wage or a toll.

**Back up `pintecon.db`** together with your worlds. It holds every treasury balance and the full ledger.

## config.yml

| Key | Default | Meaning |
|---|---|---|
| `currency.singular/plural` | Ducket / Duckets | Used in chat messages. |
| `towns.<id>.display-name` | | Name shown in chat. The `<id>` (lowercase a-z, 0-9, _) is used in every command. |
| `towns.<id>.starting-balance` | `0` | Paid in **once**, when the town's treasury is first created. It's logged as a `SEED` ledger row so your M2 seed is auditable. Changing it later does nothing; use `treasury deposit`. |
| `wages.enabled` | `true` | Master switch for NPC wages. |
| `wages.check-interval-seconds` | `60` | How often due wages are checked. |
| `wages.notify-admins-on-town-skip` | `true` | Tell online `pintecon.admin` users when a town can't afford a wage. |
| `tolls.enabled` | `true` | Master switch for tolls. |
| `tolls.default-cooldown-minutes` | `10` | Cooldown given to new toll zones. |
| `tolls.notify-player` | `true` | Chat line when a player pays or misses a toll. |
| `tolls.charge-on-teleport` | `true` | Also charge players who teleport into a toll zone (ender pearl, chorus fruit, `/tpa`, `/home`, `/warp`). Off means pearls and `/tpa` skip tolls. |
| `tolls.full-height` | `true` | `toll create` stretches the region from the bottom to the top of the world, so nobody can fly over or tunnel under it. Linked regions are used as they are. |
| `storage.sqlite-file` | `pintecon.db` | Database file inside the plugin folder (changes need a restart). |
| `debug` | `false` | Extra console lines, e.g. "entered toll within cooldown". |
| `tax.types.transaction.default-rate` | `0.05` | Shop tax (5%). Buyers pay price + tax, sellers receive price − tax. |
| `tax.types.transaction.town-rates` | `roto_kaiishi: 0.0` | Per-town overrides. Roto taxes no sales, per the lore. |
| `tax.section-towns` | `{}` | Tax an ESGUI section that isn't in a roster by naming its town. |
| `tax.notify-player` | `true` | Chat line showing the tax in each trade. |
| `roster.enabled` / `push-on-startup` | `true` / `true` | Push rosters into ESGUI on start and on `/pintecon reload`. |
| `roster.hide-town-sections` | `true` | Town sections don't appear in `/shop`; shopkeepers open them. |
| `roster.require-shopkeeper` / `shopkeeper-range` | `true` / `12` | A town-shop trade only goes through if the shop was opened from its NPC, and the player is within 12 blocks of where they opened it. |
| `roster.esgui-reload-command` | `sreload` | Run after a push that changed files. |
| `roster.disable-sections` | the 19 vanilla sections | Set to `enable: false` on every full push. The files are kept. |

Towns at launch: `aleforge`, `providence`, `shanty_town`, `roto_kaiishi`. A town removed from config keeps its balance and history in the database but becomes inactive (warning on load).

## Commands

Everything except `status` needs `pintecon.admin` (ops by default). Alias: `/pe`. All arguments tab-complete.

| Command | What it does |
|---|---|
| `/pintecon` or `/pintecon status` | Version, Vault provider, database, towns, and whether Citizens and WorldGuard hooked. |
| `/pintecon reload` | Re-reads config.yml, wages.yml and tolls.yml. |
| `/pintecon treasury list` | All towns and balances, plus the total held by treasuries. |
| `/pintecon treasury balance <town>` | One town's balance. |
| `/pintecon treasury deposit <town> <amount> <reason...>` | Admin deposit (ledger type `ADMIN`). |
| `/pintecon treasury withdraw <town> <amount> <reason...>` | Admin withdrawal. Refused if the treasury would go negative. |
| `/pintecon treasury log <town> [n]` | Last *n* ledger rows (default 10, max 100). |
| `/pintecon wage set <npcId> <payer> <town> <amount> <intervalMinutes>` | `payer` = a player name or `town:<id>`. `town` = the treasury that **receives** the wage. Replaces any existing wage on that NPC and restarts its clock. |
| `/pintecon wage remove <npcId>` | Removes the wage. |
| `/pintecon wage list` | All wages with minutes until next payout. |
| `/pintecon toll create <name> <town> <fee> [cooldownMin]` | Turns your **WorldEdit cuboid selection** into a WorldGuard region `pintecon_toll_<name>` and charges `fee` on entry. |
| `/pintecon toll link <name> <region> <town> <fee> [cooldownMin]` | Uses an **existing** WorldGuard region in your current world. Removing the toll leaves that region alone. |
| `/pintecon toll remove <name>` | Removes the toll (and its region, if PintEcon created it). |
| `/pintecon toll list` | All toll zones. |
| `/pintecon roster push <town>` or `push all` | Re-reads the roster files, writes them into ESGUI, and runs `sreload` if anything changed. `all` also retires dropped shops and disables the vanilla sections. |
| `/pintecon roster list [town]` | Roster shops. With a town, it also lists every item and price. |
| `/pintecon roster shopkeepers` | Which NPC id opens which shop. |

Permissions: `pintecon.status` (everyone), `pintecon.admin` (op), `pintecon.toll.bypass` (never charged tolls), `pintecon.shop.anywhere` (trade in town shops without a shopkeeper). The last two are off by default, even for ops.

## How it behaves

**Treasuries.** Balances are stored as whole hundredths, so there's no floating-point drift. Every change is one database transaction that updates the balance and writes the ledger row together. A withdrawal or transfer that would push a treasury below zero is refused and nothing moves.

**Wages.** Every check, each wage whose interval has passed is *settled*: the payer pays the receiving town's treasury, or the payout is **skipped** if the payer can't afford it. A skipped wage isn't owed later. The skip is logged, and the payer is told if online (for a town payer, online admins are told). The last-settled time is stored in the database, so a restart neither double-pays nor resets the clock. After downtime, each NPC is paid **once**, not once per missed interval. A town can't pay a wage into its own treasury. If an NPC is deleted from Citizens, its wage pauses with one warning and stays in wages.yml.

**Tolls.** A player is charged when they **enter** a toll region, whether walking or riding a boat, horse or minecart. Teleporting in (ender pearl, `/tpa`, `/home`...) is charged too, unless `charge-on-teleport` is off. Cooldowns are per player, per toll, kept in memory, so they reset on restart. Even with a 0-minute cooldown, two entries within 2 seconds count as one crossing, because a rider fires two move events.
**Unpaid tolls never block movement. This is deliberate for this version.** The player is let through, told, and the miss is logged as `[Toll] UNPAID`.

Lore note: under Gideon's policies, Aleforge has road tolls but **no sea docking tolls**.

**Shop tax.** PintEcon listens to ESGUI's `PreTransactionEvent` and works out the tax on the final price. Buyers are charged price + tax and sellers receive price − tax. Once ESGUI reports the trade succeeded (`PostTransactionEvent`), the tax goes into the owning town's treasury as a `TAX` ledger row. Failed or cancelled trades collect nothing. A sell-all that spans several towns is split by each item's value. Only Vault (Duckets) trades are taxed.

**Rosters → ESGUI.** Each shop in `rosters/<town>.yml` becomes ESGUI `sections/<id>.yml` + `shops/<id>.yml` in the enabled ESGUI folder (Premium preferred). The push follows these rules:
- PintEcon only writes files that start with `# MANAGED BY PintEcon`. It **refuses to overwrite** an ESGUI file it didn't create.
- **Nothing is ever deleted.** Shops dropped from a roster, and the vanilla sections, are set to `enable: false`.
- Files are only rewritten (and `sreload` only run) when their content changed.
- The push is **one-way**: edits made in ESGUI's files or in-game editor are overwritten by the next push.
- Item keys come from the material (or `id:`), not from list position, so reordering a roster doesn't shift Premium's stock counts onto other items.
- `sell` higher than `buy` is rejected, because that would let players loop buy-and-sell for free money.
- **Arbitrage scan:** on every load, PintEcon checks *all* rosters for an item that can be bought in one shop and sold in another for more than it cost, after tax. Each one is logged as `[Roster] ARBITRAGE ...`. Arbitrage between towns is part of the design doc, so it's a warning, but an **unlimited** loop is a money printer. Give the selling shop a `sell-limit` (or the buying shop a `stock`) to cap it.
- The `esgui:` passthrough can't set `buy`, `sell`, `economy`, `buy-prices`/`sell-prices` or the stock keys; those are stripped with a warning. `dynamic-pricing` and `*-commands` are allowed but flagged.

**Shopkeepers.** Putting `npc: <id>` on a roster shop makes that Citizens NPC open it on right-click. This runs ESGUI's console command `/shop <section> <player>`, so players need no ESGUI permissions. With `require-shopkeeper` on, any trade in a town section is cancelled unless the player opened that shop from its NPC and is still nearby. That includes `/sellall`, `/sellgui` and remote `/shop`. This keeps travel, tolls and town prices meaningful.

**Console log tags** (grep the server log for these):
`[Config]` `[Hook]` `[Storage]` `[Treasury]` `[Wage] PAID|SKIP|SET|REMOVED` `[Toll] PAID|UNPAID|REMOVED` `[Tax] <amount> -> <town>|SKIP|BLOCKED` `[Roster]`

## For other plugins

```java
TreasuryService t = Bukkit.getServicesManager().load(TreasuryService.class);
long cents = Money.parse("12.50");
TxResult r = t.withdraw("aleforge", cents, LedgerType.ADMIN, "bought a ship", "MyPlugin");
if (!r.success()) { /* r.status() == INSUFFICIENT_FUNDS, UNKNOWN_TOWN, ... */ }
```

## Tier 1 in-game test checklist

Use a test player with some Duckets (`/eco give <you> 100`) and a second, broke account if you have one.

**Startup & status**
- [ ] Console shows `[Hook] Vault economy provider: Essentials...`, `[Hook] Citizens ... found`, `[Hook] WorldGuard ... found`, `[Treasury] Created treasury 'aleforge'...` (x4), and `PintEcon 1.0.0 enabled.`
- [ ] `/pintecon` lists all of the above as ok.

**Treasury**
- [ ] `/pe treasury list` shows 4 towns at 0.00.
- [ ] `/pe treasury deposit aleforge 100 test seed` → 100.00.
- [ ] `/pe treasury withdraw aleforge 150 too much` → **refused**, balance still 100.00.
- [ ] `/pe treasury withdraw aleforge 40 test` → 60.00.
- [ ] `/pe treasury log aleforge` shows SEED, ADMIN +100, ADMIN -40.
- [ ] Restart the server → `/pe treasury balance aleforge` is still 60.00.

**Wages** (find an NPC id with `/npc list` or `/npc select` + `/npc id`)
- [ ] `/pe wage set <id> <yourname> aleforge 5 1` → confirmation. `/pe wage list` shows it.
- [ ] Wait ~1-2 min → your balance −5, `/pe treasury balance aleforge` +5, console `[Wage] PAID`.
- [ ] Spend down to under 5 Duckets → next minute: chat "Couldn't pay ..." + console `[Wage] SKIP`. The treasury is unchanged.
- [ ] `/pe wage set <id> town:providence aleforge 5 1` with Providence at 0 → `[Wage] SKIP` + admin chat alert. Deposit 20 into Providence → next minute Providence −5, Aleforge +5.
- [ ] `/pe wage set <id> town:aleforge aleforge 5 1` → refused (a town can't pay itself).
- [ ] `/pe wage remove <id>` → no more payouts.

**Tolls**
- [ ] `//wand`, select a stretch of road (`//expand 10 up` so riders are covered), then `/pe toll create barley_road aleforge 2`.
- [ ] Walk in → charged 2, chat "Paid a 2.00 Duckets toll to Aleforge", console `[Toll] PAID`, Aleforge +2.
- [ ] Walk out and back in within 10 min → **not** charged.
- [ ] Ride a horse or boat into a second toll zone → charged once.
- [ ] As a broke player, walk in → let through, red chat line, console `[Toll] UNPAID`.
- [ ] Give yourself `pintecon.toll.bypass` → never charged.
- [ ] `/pe toll remove barley_road` → region gone (`/rg list`), no more charges.
- [ ] `/pe toll link docks <existingRegion> shanty_town 1` → charges on entry. `/pe toll remove docks` leaves the region in place.

**Reload**
- [ ] Change `tolls.default-cooldown-minutes` to 1, run `/pe reload` → console `[Config] Loaded: ...` with the new value.

## Tier 2 setup (EconomyShopGUI-Premium)

1. **Switch to Premium.** Your server currently runs `EconomyShopGUI-7.0.2.jar`, which is the **free** edition (Premium is on the v6.x line). Stop the server, remove the free jar, add the `EconomyShopGUI-Premium` jar, and start. Premium uses its own `plugins/EconomyShopGUI-Premium/` folder.
2. **Write a roster** per town: copy `plugins/PintEcon/rosters/_example.yml` to `rosters/aleforge.yml` (etc.) and edit it. Files starting with `_` are ignored.
3. **Place shopkeepers**: `/npc create Brewmaster`, note its id, and put `npc: <id>` on the shop in the roster.
4. Run `/pintecon roster push all`. This writes the town sections, disables the vanilla ones and runs `/sreload`.
5. Optional cleanup: your custom `Eclecticboneybazzar` files have **no `.yml` extension**, so ESGUI has never loaded them. Either rename them to `.yml`, or better, move those items into a town roster (e.g. Aleforge Bazzar).

### Roster file reference (`rosters/<town>.yml`)

```yaml
town: aleforge                 # town id from config.yml
shops:
  aleforge_brewers_lane:       # ESGUI section id: a-z 0-9 _, unique across all towns. Don't rename once live.
    title: "&6&lBrewers Lane"  # GUI title
    icon: BARREL               # icon material
    npc: 12                    # shopkeeper NPC id(s): 12 or [12, 31]
    rows: 6                    # 2-6 GUI rows per page (bottom row is ESGUI's nav bar)
    items:
      - material: WHEAT        # required
        buy: 4.00              # required; base price before tax; -1 = can't buy
        sell: 1.50             # required; -1 = can't sell; must be <= buy
        stock: 512             # server-wide stock (stock-limit-global); omit = unlimited
        restock: "12h"         # refill this long after selling out (auto-restock-global)
        restock-schedule: "0 0 6 * * ?"   # OR refill on a schedule, Quartz cron (auto-restock-global-frequency)
        refill-on-sell: true   # player sales add back to stock (refill-stock)
        sell-limit: 64         # shop stops buying after this many (sell-limit-global)
        sell-restock: "1d"     # ...and starts again after this (auto-restock-global-sell)
        id: wheat_premium      # stable key; only needed when a material appears twice
        name: "&eBarley"       # display name
        lore: ["&7line 1"]     # lore lines
        esgui: { }             # any other ESGUI item keys, copied through as-is
```

Durations look like `30m`, `12h`, `1d` or `1d 12h`. A bad line is skipped with a `[Roster]` warning naming the file, shop and item number. One bad line never blocks the rest.

## Exploit audit & simulation

`gradlew.bat test` runs `EconomySimulationTest` (legacy mode) and `FixedSupplySimulationTest` (fixed supply, report in `build/reports/fixed-supply-simulation.md`). It wires the **real** treasury, tax engine, toll cooldowns and wage rules to a fake Vault economy and a fake EconomyShopGUI (buys remove money, sells add it, like the real one). It then tries every exploit we could think of, plus 40,000 hostile random actions per tax-rounding rule. After **every** action it checks that players + treasuries equal what ESGUI minted and burned, plus legitimate tax and admin moves. It also checks that no trade ever deposits more tax than the player actually paid. The results go to `build/reports/economy-simulation.md`.

Some things the simulation can't cover, because they live outside PintEcon. Check these on the server:
- **ESGUI's own config** (`plugins/EconomyShopGUI-Premium/config.yml`): keep global dynamic pricing off, and don't give players discount or sell-multiplier permissions (`EconomyShopGUI.discounts.*` and similar). A sell bonus can push a sell price above another shop's buy price, and the arbitrage scan can't see permission bonuses.
- **ESGUI sells always create money** and buys always destroy it. That's how ESGUI works. Use `sell-limit` on anything farmable to keep M2 flat.
- **Essentials `/eco give`** and `/pay` move money outside PintEcon's ledger.
- **Unpaid tolls are let through** (by design). A player can hand their money to a friend before crossing.
- **Sections not in any roster and not disabled** (e.g. a renamed `Eclecticboneybazzar.yml`) are untaxed and can be traded from anywhere.
- **First live tax trade:** if the console says `[Tax] NOT collected ... PRICE_NOT_APPLIED`, ESGUI is reporting a different final price than the one PintEcon set. PintEcon then deliberately collects nothing rather than risk creating money. Send me that log line.

## Tier 2 in-game test checklist

Do these after installing **EconomyShopGUI-Premium** and writing at least one roster. Copying `_example.yml` to `rosters/aleforge.yml` is enough to start; set its `npc:` ids to real NPCs.

**Startup & push**
- [ ] The console shows:
  - `[Hook] EconomyShopGUI-Premium ... (Premium) found`
  - `[Roster] Loaded N shop(s)`
  - `[Roster] Wrote ESGUI section aleforge_brewers_lane`
  - `Disabled vanilla ESGUI section Blocks` (and the other vanilla sections)
  - `Running 'sreload'`
- [ ] `/pintecon` shows ShopGUI ok (Premium), Shop tax 5.00%, Rosters 2 shop(s).
- [ ] `plugins/EconomyShopGUI-Premium/sections/aleforge_brewers_lane.yml` exists and starts with `# MANAGED BY PintEcon`. `sections/Blocks.yml` now says `enable: false`.
- [ ] `/shop` no longer shows the vanilla categories or the hidden town shops.
- [ ] Restart the server: the console says `0 written, 2 unchanged ... No changes, ESGUI not reloaded`.

**Shopkeepers & access**
- [ ] Right-click the Brewers Lane NPC → the shop opens.
- [ ] Buy 1 wheat → works.
- [ ] Walk more than 12 blocks away with the GUI closed. As an op, run `/shop aleforge_brewers_lane` and try to buy → cancelled with "Town goods can only be traded with a shopkeeper", and the console shows `[Tax] BLOCKED`.
- [ ] Hold wheat and run `/sellall` → blocked the same way.
- [ ] Give yourself `pintecon.shop.anywhere` → the remote trade now works. Remove it again.
- [ ] `/pintecon roster shopkeepers` lists both NPCs by name.

**Tax**
- [ ] Note your balance and `/pe treasury balance aleforge`. Buy 10 wheat at the shopkeeper (10 × 4.00 = 40.00):
  - you pay **42.00**
  - chat says "Includes 2.00 Duckets Aleforge tax"
  - the treasury goes up by 2.00
  - the console shows `[Tax] 2.00 -> aleforge (buy 10x WHEAT @ aleforge_brewers_lane by <you>)`
- [ ] Sell 10 wheat (10 × 1.50 = 15.00) → you receive **14.25**, chat says "Withheld: 0.75 Duckets Aleforge tax", and the treasury goes up by 0.75.
- [ ] `/pe treasury log aleforge` shows both TAX rows.
- [ ] Try to buy with too little money → the trade fails and **no** TAX row is added.
- [ ] Make a `rosters/roto_kaiishi.yml` shop, push it, and trade there → no tax (Roto is 0%).
- [ ] Set `default-rate: 0.10`, run `/pe reload`, and buy again → 10% tax.

**Stock (Premium)**
- [ ] In the example, Spyglass has `stock: 4`. Buy 4 → the 5th buy fails ("out of stock"), and no tax is collected for it.
- [ ] Wheat has `refill-on-sell: true`, so selling wheat back raises its stock again.

**Editing rosters**
- [ ] Change wheat's `buy:` to 5 and run `/pe roster push aleforge` → "1 written ... ESGUI reloaded", and the GUI shows the new price.
- [ ] Delete the `aleforge_bazzar` shop from the roster and run `/pe roster push all` → the console shows `Retired section aleforge_bazzar`. Its file still exists, with `enable: false`.
- [ ] Hand-make a `sections/aleforge_test.yml` in ESGUI, then add a roster shop named `aleforge_test` and push → `REFUSED [aleforge_test]`, and your file is untouched.
- [ ] Put a typo in a roster (`material: WHEATT`) and run `/pe roster push all` → `[Roster] aleforge.yml > aleforge_brewers_lane item #1: unknown material`, and the rest still pushes.

## Tier 3a: fixed money supply, tills, bankruptcy, dynamic pricing

### How it works
- **Genesis.** The first time the server starts with `money-supply.enabled: true`, PintEcon creates the **Isles Reserve** (`reserve-seed`, default 100,000) and fixes the supply. The supply is every player's balance plus every account. From then on only `/pintecon supply mint|burn` can change it, and both are logged.
- **The Vault guard.** PintEcon loads before every plugin that uses Vault and puts itself between them and Essentials. When a plugin pays a player (a Dice win, a Denizen reward, a SignShop sale), the money comes **out of the reserve**, and if the reserve can't cover it the payment is **refused**. When a plugin charges a player, the money goes **into** the reserve. The ledger names the plugin ("paid Steve via Dice").
- **The auditor.** Every `audit-minutes` it recounts every Ducket. Money created outside Vault (e.g. `/eco give`) shows up as a **LEAK** alert, and with `auto-correct-leaks` the reserve absorbs it.
- **Shop tills.** Each roster shop has its own cash. Players' purchases pay into it and players' sales are paid out of it. When it's empty, the shop stops buying ("can't afford to buy that right now"). Every sweep, surplus above `max` goes to the town treasury and a till below `target` is topped up from it. There's **no floor**.
- **Bounded arbitrage.** Town prices differ, so savvy traders can buy cheap in one town and sell dear in another. Every Ducket they make comes out of the selling shop's till, and through its top-ups, out of that town's treasury. It pays well and it's finite, and it can drain a town into bankruptcy. `[Roster] Arbitrage route ...` lines in the console list where traders can profit.
- **Bankruptcy.**
  - Alerts fire as a town falls below 50% / 25% / 10% of its `healthy-balance`.
  - A town is **BANKRUPT** when its treasury is empty *and* it fails an obligation (topping up a till, a town wage). Its shops keep selling but stop buying as their tills run dry, town wages skip, and tolls still collect. It stays bankrupt until a GM runs `/pintecon town resolve <town>`.
  - A bankrupt shop reopens by itself once refilled. A player-owned shop (a later feature) reverts to its town.
  - On a town bankruptcy PintEcon fires `TownBankruptEvent`, runs the `canon.on-town-bankrupt` commands, and posts to the Discord webhook. That's your canon trigger.
- **Dynamic pricing.**
  - Each shop's `volatility` (calm/normal/volatile/wild) becomes EconomyShopGUI-Premium's own dynamic pricing in that section, so prices swing **fast and hard locally**.
  - Hourly, PintEcon nudges every *other* town's prices by a quarter of the Isles-wide demand, capped at ±15%. That's **slow and weak elsewhere**.
  - `/pintecon prices <material>` shows both.

### Commands
| Command | What it does |
|---|---|
| `/pintecon supply` | Recounts the supply now: players / towns / tills / reserve, drift and velocity. |
| `/pintecon supply mint\|burn <amount> <account> <reason>` | Deliberately changes the supply (`pintecon.supply`). |
| `/pintecon till list [town]` / `till sweep` | Shop tills against target/max; run a sweep now. |
| `/pintecon town status [town]` / `town resolve <town> [note]` | Town health; clear a bankruptcy after the canon event. |
| `/pintecon alerts [n]` | Recent economy alerts. |
| `/pintecon prices <material>` | Each town's price, drift factor, volatility and 24h net flow. |
| `/pintecon treasury deposit\|withdraw` | Now a transfer **from/to the reserve**, which keeps the supply fixed. |

### Server settings to change for a fixed supply
Not everything goes through Vault, so the guard can't see these. Change them, or the auditor will report leaks:

| Where | Setting | Why |
|---|---|---|
| Essentials `config.yml` | `starting-balance: 0` | PintEcon pays new players `new-player-stipend` from the reserve instead. |
| Essentials `config.yml` | `min-money: 0` | The default `-10000` lets balances go into debt, which creates money. |
| Essentials `config.yml` | `command-costs: {}` | Command costs destroy money without Vault. |
| Essentials `config.yml` | remove `buy`, `sell` (and any sign with a cost) from `enabledSigns` | Server sign shops create and destroy money. `trade` signs are fine. |
| Essentials `kits.yml` | remove `$` lines | Money in kits is created from nothing. |
| LuckPerms | deny `essentials.eco`, `essentials.sell`, `essentials.signs.use.buy`, `essentials.signs.use.sell` | `/eco` and `/sell` bypass Vault. **Ops ignore denials**, so play staff accounts without op. |
| SignShop | deny admin/infinite sign types | Through the guard they're paid from the reserve and would slowly drain it. Player chest shops are fine. |
| EconomyShopGUI-Premium `config.yml` | `dynamic-pricing.enabled: true`, `enable-discounts: false`, `enable-sell-multipliers: false` | Turns on local dynamic pricing. Discounts and sell multipliers would bend prices past what the arbitrage check expects. |
| Denizen, Dice, PlayerVaults, Cigarette, BreweryX | nothing, *if* they pay through Vault | The guard covers them. If any pays another way, the auditor's LEAK alert will show it. |
| Host panel | add a port for the dashboard | See below. |

### GM dashboard
1. In your host's panel, add a port to the server (often **Network → Allocations**).
2. In `plugins/PintEconDashboard/config.yml`, set `port` to it and `public-url` to the address you'll type in a browser, e.g. `http://123.45.67.89:8151`. Restart.
3. In game, run `/dashboard` (ops by default, permission `pintecon.dashboard`). Click the link; it works once and expires in 10 minutes. You stay logged in for 12 hours.

The dashboard is **read-only**: there is no button or endpoint that changes anything. Its tabs:
- **Overview:** supply, drift, velocity, where the Duckets are, 7-day charts, latest alerts
- **Towns & tills:** health bars, bankruptcy, 24h income, every till
- **Market:** every item's price per town, drift and net demand
- **Players:** wealth ranking and top shop traders
- **Ledger:** searchable
- **Alerts**

It's plain HTTP, so don't open it on public Wi-Fi you don't trust. A stolen session can only *view*.

### Tier 3a in-game test checklist
- [ ] First start: console `[Supply] GENESIS: money supply fixed at ...` and `[Guard] Vault economy guard active`. `/pintecon` shows Money supply FIXED and Vault guard active.
- [ ] `/pintecon supply` → drift 0.00.
- [ ] `/eco give <you> 50` (from console), wait for the audit (or run `/pintecon supply`) → LEAK alert, and the reserve absorbs it.
- [ ] A new player joins → gets `new-player-stipend` from the reserve, console `[Supply] STIPEND`.
- [ ] A Dice/Denizen payout → the ledger shows `GUARD ... via Dice` on the reserve.
- [ ] Sell to a roster shop until its till is empty → "can't afford to buy that right now". `/pintecon till list` shows EMPTY.
- [ ] `/pintecon till sweep` → the till is topped up from the town.
- [ ] Drain a test town (withdraw its treasury to 0, empty a till, sweep) → WATCH/WARNING/CRITICAL alerts, then **BANKRUPT**; canon commands run; Discord post (if set). `/pintecon town resolve <town>` clears it.
- [ ] Set a shop to `volatility: wild`, push, buy a lot → its price climbs in the GUI within minutes. After an hour, `/pintecon prices <item>` shows other towns drifting.
- [ ] `/dashboard` → the link opens the dashboard, and every tab loads.

## Tier 3b: market mechanics (Parts 1–3)

Design notes, decisions and the open-questions list are in `docs/TIER3B-PLAN.md`. The flow-of-funds table is in `docs/ARCHITECTURE.md`.

### Part 1: groundwork
- **Account kinds.** Every account id is a town, `reserve`, or `<kind>:<name>`: `till:` (shop tills, town- or player-owned), `fx:` (exchange booths, Part 4), and `bank:` / `escrow:` / `insure:` / `company:` reserved for later tiers. `/pintecon supply` and the dashboard's "Where the Duckets are" split money by kind, including player-owned tills.
- **Times are 12-hour AM/PM** everywhere staff look (commands and dashboard), in the zone set by `time-zone` (blank = the server's). This was 24-hour before, so it counts as a fix.
- New ledger types: `FX`, `RENT`, `LICENCE`, `LOT`, `INTEL`, `PAYOUT`. The database records `schema_version = 2`.

### Part 2: prosperity-linked restock & anti-farm caps
- Every hour each town gets a **prosperity index** (0–1) from three parts: its treasury against `healthy-balance`, its net treasury change over 7 days, and its shop trade volume. The weights are in `prosperity:`.
- The index picks a **band** that scales every ESGUI restock timer in that town's shops. A `destitute` town restocks at ×0.25 speed (a 12h restock takes 2 days), which is the floor: it never stops. A `booming` town restocks at ×1.5.
- Moving *up* a band needs a margin, so a wobbling town doesn't rewrite ESGUI files every hour. Files are only rewritten (and `sreload` run) when a town changes band.
- **Fixed-time restocks** (`restock-schedule`, cron) can't be stretched, so a roster item can give one schedule per band:
  ```yaml
  restock-schedule: { default: "0 0 6 * * ?", destitute: "0 0 6 ? * MON", booming: "0 0 6,18 * * ?" }
  ```
  Without a band entry, the cron is used as written (logged once).
- **Anti-farm:** ESGUI Premium caps per player, set per roster item:
  - `sell-limit-player: 32` + `sell-restock-player: "1d"`: each player can sell 32 of this item here per day.
  - `stock-player` + `restock-player`: a per-player buy cap.

  When a cap is hit, ESGUI shows the player its own "sell limit reached" message. Note these caps count **per item per shop**, not per town.
- Tills still have **no floor**, so bankruptcy stays possible.

### Part 3: price modifiers
- Shelf price = **roster base × Isles drift × modifiers** (each scope capped), applied to buy *and* sell so a shop never buys for more than it sells. ESGUI's local swing comes on top.
- **Standing trade relations** go in `modifiers.standing` in config, e.g. Providence armor ×0.85. The examples ship *off*: that's your lore policy to set.
- **Timed modifiers** are added in game: `/pintecon modifier add providence #armor x0.85 3d Patmos smithies`. Targets can be `all`, a material, or a `#category` from `categories:`.
- Modifiers reach the shops at the next **hourly price cycle**, together with drift, as one push, and only if a price moved more than 0.5%. Use `/pintecon roster push all` to apply them now.
- Drift and modifiers are stored separately, so modifiers never compound.
- After a push that changed prices, the arbitrage scan re-runs on the new prices and logs any **new** route.
- Every price change is kept in a price history; on the dashboard, click a Market row to see it.

### Commands
| Command | What it does |
|---|---|
| `/pintecon modifier add <town\|*> <all\|MATERIAL\|#category> <x0.85\|+20%\|-15%> <12h\|3d\|forever> <reason...>` | Adds a price modifier. |
| `/pintecon modifier remove <id>` / `modifier list [town]` | Removes one; lists live, scheduled and standing modifiers. |
| `/pintecon prices <material>` | Each town's shelf price, effective factor (and drift), volatility, 24h net trade. |
| `/pintecon prices explain <town> <material>` | Base → drift → each modifier → caps → shelf price → ESGUI's local swing. |
| `/pintecon town status [town]` | Now also shows the prosperity band, index and restock speed. |

### New console tags
`[Prosperity]` (band changes), `[Modifier] ADD|REMOVE`, `[Pricing]` (price cycle), `[Roster] Arbitrage route (new at current prices)`

### Tier 3b in-game test checklist (Parts 1–3)
**Part 1**
- [ ] `/pintecon supply` shows the buckets; times in `/pintecon treasury log aleforge` and `/pintecon alerts` read like `Oct 7, 10:30 PM`.
- [ ] Set `time-zone: "America/New_York"` and `/pintecon reload` → the times shift accordingly.

**Part 2**
- [ ] After startup, the console shows `[Prosperity] <town> is <band> (index …): shops restock at x… speed` for every town.
- [ ] `/pintecon town status` shows each town's band.
- [ ] Withdraw most of a test town's treasury (`/pe treasury withdraw <town> …`). Within an hour (or after a restart) it drops a band, and the console says it's re-pushing rosters. Its ESGUI `shops/<section>.yml` `auto-restock-global` values are now longer (e.g. 12h → 1d).
- [ ] A roster item with per-band `restock-schedule` gets that band's cron in the ESGUI file.
- [ ] Give an item `sell-limit-player: 5`, push, and sell 5 → the 6th sale is refused with ESGUI's sell-limit message. Another player can still sell.

**Part 3**
- [ ] `/pintecon modifier add providence #armor x0.85 1h Test` → `#<id>`. `/pintecon modifier list` shows it.
- [ ] `/pintecon prices explain providence IRON_CHESTPLATE` (with a roster shop selling it) shows the modifier and the shelf price ×0.85.
- [ ] `/pintecon roster push all` → the ESGUI GUI shows the cheaper armor (buy and sell both ×0.85).
- [ ] After an hour the modifier expires. At the next price cycle, prices return and the console logs `[Pricing] … re-pushing rosters`.
- [ ] Add `x3` on one material twice → `explain` shows `Capped: x9.000 -> x2.000`.
- [ ] Dashboard → Market shows the modifiers panel and Factor/Drift/Modifiers columns. Clicking a row draws its price history.

## Tier 3b Part 4: currency exchange

### How it works
- Each town has its own money: **media** in `exchange.media` (default: Shanty Shell, Providence Mark, Aleforge Cask Note).
- `type: token` = a PintEcon-issued item. It's tagged, so it can't be forged, and can't be placed, eaten, crafted, smelted, brewed or anviled.
- `type: item` = a plain vanilla item (pick a non-farmable one). Booths only take the plain item, no names or enchantments.
- **Booths** live in `exchange.yml`, made with `/pintecon exchange booth create`.
- Players use a booth by standing in its WorldGuard region or clicking its NPC, then `/exchange buy|sell`.
- Each booth has an `fx:<booth>` account and an item stock. Every trade is a transfer, so **no Duckets are created**.
- **Rates** are per town per medium: a mid rate and a spread. Player buys at mid + half the spread, sells at mid − half (rounded against the player).
- Staff can override a rate (`/pintecon exchange rate`). Story shocks are modifiers on `fx:<medium>`.
- **Standard booth:** trades at mid. The whole spread plus the town's shop tax goes to the town treasury on every trade.
- Standard booth cash is topped up from / skimmed to the town hourly, like a till (no floor). A booth that can't be topped up alerts staff but is **not** a missed town obligation.
- **Black market** (`booth create <name> roto_kaiishi black`): spread 30%, no tax, keeps its spread.
- A black market is funded **only** by `/pintecon exchange fund` (a logged transfer from the Isles Reserve). Never by a town or the sweep.
- A black market opens at random hours (25% chance each hour, for 60 minutes) and posts an INFO alert when it opens.
- Optional **confiscation** (off): the watch seizes a trade. A buyer's Duckets go to the town; a seller's goods are destroyed.
- **Limits:** 500 Duckets per trade, 2000 per player per booth per day (resets at midnight in `time-zone`).
- A booth stops selling a medium when its stock runs out, and stops buying at `max-stock`.
- An empty booth refuses trades and alerts staff once.
- Creative-mode players can't trade (creative copy abuse).

### Commands
| Command | What it does |
|---|---|
| `/exchange` | At a booth: rates, stock and your daily allowance left. |
| `/exchange buy <medium> <amount>` / `sell <medium> <amount\|all>` | Trade at the booth you're at. Permission `pintecon.exchange.use` (everyone). |
| `/pintecon exchange status [booth]` | Cash, stock, open/closed, 24h volume, trigger. |
| `/pintecon exchange booth create <name> <town> [standard\|black]` | New booth (standard booths take their float from the town). |
| `/pintecon exchange booth region <name> [regionId]` | Trigger region: your WorldEdit selection, or an existing region. |
| `/pintecon exchange booth npc <name> <npcId\|none>` | Trigger NPC (Citizens). |
| `/pintecon exchange booth media <name> <all\|a,b>` / `spread <name> <0.08\|default>` / `remove <name>` | Booth settings; removing returns its cash home. |
| `/pintecon exchange rates [town]` | Every rate: mid, buy, sell, spread, shock, staff/config. |
| `/pintecon exchange rate <town> <medium> <mid> [spread] [reason]` / `rate reset <town> <medium>` | Staff rate (kept with history) / back to config. |
| `/pintecon exchange stock <booth> <medium> <qty>` | Set a booth's stock (items, not money). |
| `/pintecon exchange fund\|drain <booth> <amount> <reason>` | Reserve ↔ booth, logged `ADMIN`. |
| `/pintecon exchange market open\|close <booth> [minutes]` | Black-market hours by hand. |
| `/pintecon exchange sweep` | Run the booth top-up/skim now. |
| `/pintecon exchange trade <player> <booth> buy\|sell <medium> <qty>` | Console-safe trade for Denizen. |
| `/pintecon modifier add <town\|*> fx:<medium> -20% 2d <reason>` | A rate shock. |

### New console tags
`[Exchange]` (trades, booth floats, rate changes), `[BlackMarket]` (trades, opening hours)

### Tier 3b in-game test checklist (Part 4)
**Upgrading an existing server:** Bukkit never adds new sections to an old `config.yml`. On startup PintEcon warns `[Config] Your config.yml is missing section(s) ...` and writes the full current default to `plugins/PintEcon/config-latest.yml`. Copy the `exchange:` and `player-shops:` sections, and `tax.types.property` / `licence`, into your `config.yml`, then `/pintecon reload`.

**Setup**
- [ ] Startup console: `[Config] Exchange on: 3 medium/media …` and `[Exchange] Loaded 0 booth(s)`.
- [ ] `/pintecon exchange booth create ale_bureau aleforge` → `[Exchange] Opened booth ale_bureau with a 500.00 float from aleforge`.
- [ ] `//wand` a counter, `/pintecon exchange booth region ale_bureau` → region `pintecon_fx_ale_bureau`.
- [ ] `/pintecon exchange stock ale_bureau aleforge_note 100`.

**Trading**
- [ ] Stand in the region, `/exchange` → rates, stock 100, "you can still trade 2000.00".
- [ ] `/exchange buy aleforge_note 10` → 10 glowing Cask Notes; you paid 51.00 (+ tax once `taxFor` exists).
- [ ] `/pe treasury log aleforge` → an `FX` row "exchange spread" of 1.00.
- [ ] Try to place, craft with or put a note in a furnace → nothing happens.
- [ ] Rename a plain paper "Aleforge Cask Note" on an anvil, try `/exchange sell aleforge_note 1` with only that → "You don't have that many".
- [ ] `/exchange sell aleforge_note all` → paid 4.90 each.
- [ ] Walk out of the region, `/exchange` → "You need to be at an exchange booth".
- [ ] Switch to creative, `/exchange buy …` → refused.

**NPC**
- [ ] `/pintecon exchange booth npc ale_bureau <id>`, right-click the NPC → rates in chat; `/exchange buy` works within 6 blocks.

**Limits and empties**
- [ ] `/exchange buy providence_mark 50` → "too big a trade".
- [ ] Keep trading → after 2000.00 today: "You've hit today's limit".
- [ ] `/pintecon exchange stock ale_bureau aleforge_note 0`, try to buy → "hasn't got that many" + one WARNING alert.
- [ ] `/pintecon exchange drain ale_bureau all test`, try to sell → "can't afford to buy" + one alert. `/pintecon exchange sweep` refills it from Aleforge.

**Black market**
- [ ] `/pintecon exchange booth create roto_den roto_kaiishi black` → opened with no float.
- [ ] `/pintecon exchange fund roto_den 1000 seed`, stock it, `/pintecon exchange market open roto_den 30`.
- [ ] Buy there → spread 30%, no tax; Roto's treasury doesn't change.
- [ ] `/pintecon exchange market close roto_den` → "Nobody's here".

**Rates**
- [ ] `/pintecon exchange rate aleforge aleforge_note 6 0.04 festival` → `/pintecon exchange rates aleforge` shows `staff`.
- [ ] `/pintecon modifier add * fx:shanty_shell -20% 1h glut` → `/pintecon exchange rates` shows ×0.800 on shells.
- [ ] `/pintecon supply` → drift 0.00 after all of the above.
- [ ] Dashboard → Exchange tab shows both booths and every rate; clicking a rate draws its history.

## Tier 3b Part 5: player-owned shops

Option B (decided in `docs/TIER3B-PLAN.md`): real chests, PintEcon's own shop window, money through the normal till/tax pipeline. ESGUI and SignShop aren't used for player shops.

### How it works
- **Lots:** staff turn a WorldGuard region into a shop lot with a price and a weekly rent (`/pintecon lot create`).
- A lot made from your selection is raised above any town region around it (WorldGuard only lets a player build if they're a member of every top-priority region), and gets `use: allow` so customers can open its doors. Chests stay owner-only. For a linked existing region, PintEcon tells you the `/rg setpriority` to run if it's too low.
- A player stands in the lot and runs `/pintshop buylot`. They pay the price, the first rent and the first licence (if any) to the town, and become a member of the region so they can build.
- **Stock:** owners add chests, trapped chests or barrels inside the lot (`/pintshop chest`).
- To list an item, hold it and run `/pintshop sell <price> [amount]`. The listing is exactly that item, names and enchantments included.
- **Buying:** customers click a shop chest or the clerk NPC, or run `/pintshop visit`. They get a shop window.
- In the window, a click buys 1 and shift-click buys 10. Items come out of the real chests.
- Only the owner can open the chests.
- **Money:**
  - The customer pays the shop's own till (`till:pshop_…`, counted as a player till in the supply).
  - The town's shop tax goes from the till to the town.
  - The owner collects with `/pintshop collect`, or automatically every hour while online. Auto-collect keeps 100 in the till for rent.
- **Rent** (`tax.types.property`) is paid weekly in advance, from the till first, then the owner's wallet if the till is short.
- The **licence** (`tax.types.licence`) works the same way, monthly. Only Roto charges one by default (250), instead of sales tax.
- **Grace:** 3 days. After that the shop is **repossessed**:
  - it's marked BANKRUPT and the lot goes back to the town;
  - the owner loses build rights;
  - every item in its chests is held for them (`/pintshop escrow claim`), never deleted.
- **Staffing:** a shop trades only while its owner is online, or while a **clerk** is hired and paid.
- `/pintshop hire` spawns a Citizens NPC. Its wage (20 a day) goes from the owner's wallet to the town through the normal wage system, the first one up front.
- An unpaid clerk quits after 24 hours past due.
- **Price guide:** a listing must be within ×0.5–×3 of the town's own shop price for that item, where a town shop sells it. Named or enchanted items are exempt. Fixed limits per item are set in `price-overrides`.
- **Tokens:** they also can't go into a crafter block, be sold to villagers, or be touched in the creative inventory, which stops creative cloning.
- **Safety:**
  - hoppers, droppers and hopper carts can't move items in or out of shop chests;
  - pistons don't work next to them, and explosions skip them;
  - only the owner can break them or extend one into a double chest;
  - shulker boxes can't be shop containers.
- A purchase is one tick: stock recount → charge → take from the chests → deliver. If the chests changed, the customer is refunded.
- Chests in unloaded chunks are never loaded for a sale.
- **Wash trading:** one buyer buying from one owner 20 times or for 2000 in a day alerts staff. Report only, no penalty.
- **Other endings:**
  - `/pintshop release` gives the lot back, with no refund;
  - an owner offline for 30 days loses the lot;
  - staff can close a shop.

  All of these escrow the stock and pay the till to the owner, but aren't bankruptcy.
- **Transfer:** `/pintshop transfer <player>`. The new owner types `/pintshop accept` and pays a 10% fee to the town.
- The old owner gets the till. The chests, their contents and the clerk go with the shop. A lot with a `lien` (Tier 4) can't be transferred.
- **Bankrupt player shop reverts to its town:** that's this repossession. It fires the same `ShopBankruptEvent` (reverted = true) and `canon.on-shop-bankrupt` commands as town shops.

### Commands
| Command | What it does |
|---|---|
| `/pintshop info` | The lot you're standing in: price/rent, or its shop (and your till, rent, licence, clerk, status). |
| `/pintshop buylot` / `release confirm` | Buy the lot you're in / give your lot back. |
| `/pintshop chest [remove]` | Add (or remove) the chest/barrel you're looking at. |
| `/pintshop sell <price> [amount]` / `listings` / `unlist <#>` / `price <#> <price>` | Manage what you sell. |
| `/pintshop open` / `close` / `name <text>` / `preview` | Shop settings; preview your own window. |
| `/pintshop hire [name]` / `fire` | Clerk NPC (needs Citizens). |
| `/pintshop collect [amount]` / `stats [days]` | Take money out; revenue, tax, wages, rent, licence and net. |
| `/pintshop transfer <player>` / `accept` | Hand a shop over. |
| `/pintshop escrow [claim]` / `visit` | Items held from a closed shop; browse the shop you're standing in. |
| `/pintecon lot create <id> <town> <price> <rent> [regionId]` | New lot (no region: your WorldEdit selection becomes `pintecon_lot_<id>`). |
| `/pintecon lot set <id> <price> <rent>` / `remove <id>` / `list [town]` | Manage lots. |
| `/pintecon pshop list` / `inspect <shop>` / `close <shop> <reason>` / `tick` | Staff view, force-close, run the hourly rent round now. |

Permissions: `pintecon.pintshop.use` (everyone), `pintecon.pshop.admin` (op: open any shop chest).

### New console tags
`[PShop]` (LOT, LIST, SALE, CLERK, TRANSFER, ENDED)

### Tier 3b in-game test checklist (Part 5)
**Lots**
- [ ] `//wand` a plot, `/pintecon lot create lane1 aleforge 500 20` → region `pintecon_lot_lane1`.
- [ ] Stand in it as a normal player: `/pintshop info` → price, rent, "up front 520.00".
- [ ] `/pintshop buylot` → paid 520; `/pe treasury log aleforge` shows `LOT` and `RENT`; you can build in the lot.
- [ ] Try a second lot → "you already own 1 lot".

**Selling**
- [ ] Place a chest in the lot, look at it, `/pintshop chest`.
- [ ] Put 64 bread in it, hold one bread, `/pintshop sell 10 4` (4 bread for 10).
- [ ] Hold wheat (Aleforge sells it), `/pintshop sell 1 10` → refused by the price guide.
- [ ] On a second account, click the chest → the shop window (not the chest). Click bread → 4 bread, paid 10.
- [ ] Owner gets a chat line; `/pintshop stats` shows the sale; the till holds 10.00 (9.50 once shop tax is on).
- [ ] Owner logs out → customer: "Nobody is minding the shop".
- [ ] A hopper under the shop chest doesn't pull items. The customer can't break the chest.

**Clerk**
- [ ] Owner: `/pintshop hire Bram` in the lot → NPC spawns, 20 charged. Owner logs out → clicking Bram opens the shop and buying works.
- [ ] `/pintecon wage list` shows Bram's wage paid by the owner.

**Money**
- [ ] `/pintshop collect` → till to wallet. `/pe supply` → drift 0.00.

**Repossession** (speed it up: `tax.types.property.period-days: 1`, `player-shops.grace-days: 0`, `/pe reload`)
- [ ] Empty the owner's wallet and till, then `/pintecon pshop tick` after a day → overdue warning.
- [ ] Next round → BANKRUPT alert; the lot is for sale again; the owner can't build there.
- [ ] Chest is empty, and `/pintshop escrow claim` gives the bread back.

**Transfer**
- [ ] `/pintshop transfer <friend>`, friend `/pintshop accept` → friend pays 10% of the lot price; the old owner gets the till.

**Dashboard**
- [ ] Player shops tab shows the shop (open/unstaffed, clerk, till, 7-day sales and net) and every lot.

## Building for a newer Minecraft

Change `paperVersion` in `gradle.properties` and rebuild. The WorldGuard/WorldEdit versions are pinned to the last Java 21 releases (7.0.14 / 7.3.15). The newest ones (7.0.19 / 7.4.5) require Java 25. Bump them together with `javaRelease=25` only when the server moves to a Java 25 Minecraft version.
