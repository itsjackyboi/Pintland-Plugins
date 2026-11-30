# Tier 3b plan: market mechanics & player-owned shops

Baseline: commit `e29fe7c`, `gradlew.bat build` green, **59 tests** (matches README). The pitch was read from
`docs/economy-pitch.md` and the live Google Doc; they match.

## Discrepancies between the spec and the code / pitch (code and doc win)

| # | Spec says | Reality | What I'll do |
|---|---|---|---|
| D1 | "Per-town rates" transaction tax exists | The rates exist, but `TaxCalculator.taxFor` is still a `TODO(human)` returning 0, so **no shop tax is collected today**. Parts 4–5 (player-shop tax, black-market "no tax") depend on it. | Needs your decision (Q1). |
| D2 | Player-shop commands `/shop collect\|close\|stats\|admin` | `/shop` belongs to EconomyShopGUI; taking it over breaks the town shops. | Use **`/pintshop …`** (decided). |
| D3 | Scale `restock-schedule` by the prosperity factor | `restock-schedule` is a Quartz cron (e.g. "daily 06:00"). You can't multiply a cron. | Scale the duration keys (`restock`, `sell-restock`). For cron, allow optional per-band schedules in the roster; otherwise leave it as is and log it (Q3). |
| D4 | "Research per-player sell limits" | ESGUI Premium has them natively (`sell-limit-player`, `auto-restock-player-sell`, also `stock-limit-player`). | Expose them in the roster as `sell-limit-player` / `sell-restock-player` / `stock-player` (scaled by prosperity too). No custom quota code is needed. ESGUI counts per item per shop, not per town per day; flagged in the decisions list. |
| D5 | Times shown to players/staff use 12-hour AM/PM | `TownCommands` and `TreasuryCommands` print `MM-dd HH:mm`; the dashboard ledger uses a 24-hour stamp. | Fix in Part 1 via `CalendarClock.format` (listed as a convention fix). |
| D6 | Pitch: shops sell "a finite amount of items for sale per day" | The spec ties this to ESGUI stock + restock (already delegated), so this matches. | Nothing to do; noted for completeness. |
| D7 | Pitch (Taxes): "taxes and wages … reset how much NPCs from that town can spend each day" | Not built and not in this Tier's spec (NPC spending/contracts are Tier 4). | Out of scope, noted. |

## Gap analysis

| Part | Need | Exists | Gap |
|---|---|---|---|
| 1 | Account kinds by prefix | Hard-coded `reserve` / `till:` checks in `TreasuryService.isUsable`, `SupplyService.audit`, `PintEconAPIImpl` | `AccountKinds` registry; audit buckets per kind; `Supply` record + dashboard split by kind |
| 1 | `CalendarClock` | `System.currentTimeMillis()` everywhere | Interface + `RealTimeClock`; new schedulers use it; 12-hour formatting |
| 1 | Ledger types, schema version | `LedgerType` as text; `kv` table | New enum values; `schema_version` row |
| 2 | Prosperity index | Health levels (balance ÷ healthy), `flows`, `volumeSince` | `ProsperityService` (pure maths + store queries), weights in config |
| 2 | Restock factor in bands | Roster durations written verbatim | Band selection with hysteresis (like `HealthRules`); `EsguiShopWriter` scales durations per town band; push only on a band change |
| 2 | Anti-farm | ESGUI per-player limits (unused) | Roster keys → ESGUI keys |
| 3 | Modifiers | Drift factors in `price_factors` | `ModifierRegistry` table + service; categories in config; composition `drift × Π mods` in the writer only |
| 3 | Price history / explain | — | `price_history` table; `/pintecon prices explain`; dashboard panel |
| 4 | Exchange | — | Media (PDC tokens), rates, booths (`exchange.yml`), `fx:` accounts, sweep, black market |
| 5 | Player shops | Player-owned till reserved; health revert implemented | Lots, shops, GUI, staffing, rent/licence, guardrails, P&L, wash flags |
| 6 | Events / leaks / reports | `AlertService`, `canon:` pattern, `flows` | `EconomicEvent`, leak books, informant tip, insider report, Merchant's Ledger |

## Schema additions (all `CREATE TABLE IF NOT EXISTS`, via `EconomyStateStore` or sibling interfaces)

- `kv.schema_version = 2` (no destructive migration needed; new tables only).
- Part 2: `prosperity (town PK, band TEXT, index REAL, updated)`.
- Part 3: `modifiers (id PK, scope, target, op, value, source, reason, starts_at, expires_at, created_by)`, `price_history (ts, town, material, factor)`.
- Part 4: `fx_rates (town, medium, mid_cents, spread, updated)`, `fx_rate_history`, `fx_daily (player, booth, day, volume)`, `fx_items (booth, medium, qty)` (the booth's item reserve).
- Part 5: `lots`, `pshops`, `pshop_listings`, `pshop_escrow (owner, item_bytes, qty, reason, ts)`, `pshop_stats`, `wash_pairs`.
- Part 6: `econ_events`, `event_effects`, `leaks_delivered`.

## Config additions (one-line load summary each)

`prosperity:` (weights, floor 0.25, ceiling 1.5, bands, recovery margin) · `categories:` (material lists) ·
`modifiers:` (cap per scope, push threshold) · `exchange:` (media, black-market settings; booths live in `exchange.yml`) ·
`player-shops:` (min/max price multipliers, grace days, abandonment days, transfer fee) · `tax.types.property` / `licence`
(now loaded by `TaxPolicy`) · `events:` (`on-public` hooks, informant price, ledger book price).

## New classes (Bukkit-free core, thin adapters)

- **Part 1:** `account/AccountKinds`, `time/CalendarClock`, `time/RealTimeClock`
- **Part 2:** `prosperity/ProsperityIndex` (pure), `prosperity/RestockBands` (pure, hysteresis), `prosperity/ProsperityService`, `prosperity/ProsperitySettings`
- **Part 3:** `modifier/Modifier`, `modifier/ModifierRegistry` (service + store), `modifier/PriceComposer` (pure: base × drift × Π mods, clamp, explain), `modifier/Categories`
- **Part 4:** `exchange/Medium`, `exchange/TokenFactory` (PDC), `exchange/RateTable`, `exchange/Booth`, `exchange/BoothRegistry` (`exchange.yml`), `exchange/ExchangeService` (pure money logic), `exchange/BlackMarket`
- **Part 5:** `pshop/Lot`, `pshop/PlayerShop`, `pshop/ShopGui`, `pshop/PlayerShopService` (pure money logic), `pshop/ContainerGuard` (listeners), `pshop/WashDetector`, `command/PintShopCommands`
- **Part 6:** `event/EconomicEvent`, `event/EventService`, `event/LeakService`, `event/InsiderReport` (pure), `event/MerchantsLedger`

## Decisions with reasons

1. **Part 5: option B (a thin custom layer, chest-backed).** Option A (ESGUI sections) can't represent *specific* items. ESGUI shop items are templates, so a player's enchanted sword, a named BreweryX brew or a lore book can't be listed, and those are what player shops on a lore server sell. A also forces an `sreload` (which closes every open shop GUI) on each owner price edit. Option C (SignShop): its player shops pay owner-to-buyer through Vault directly, which skips the till, tax, staffing, rent and health pipeline entirely. B reuses the money pipeline (till account, `collectFromPlayer`, tax, health, wages) and owns the GUI plus dupe-safety, which I'll test explicitly.
2. **Modifiers live only in the price composer.** `price_factors` keeps pure drift (no compounding); history stores the *effective* factor.
3. **Prosperity bands, not continuous factors.** These are 5 bands (`destitute 0.25`, `poor 0.5`, `steady 1.0`, `thriving 1.25`, `booming 1.5`) with a recovery margin, so ESGUI files change only on a band change.
4. **Booth Ducket float = the till pattern** (top-up/skim from the treasury, no floor). Booth items are held in a DB-backed item reserve (count per medium), not physical chests: there's nothing to steal or duplicate.
5. **Black market funding** is an explicit admin transfer `reserve → fx:<booth>` (`/pintecon exchange fund`). It never auto-tops up from a town.

## Open questions (blocking marked ★)

- ~~Q1~~ **Decided:** you write `TaxCalculator.taxFor` yourself (Learn-by-Doing). Until then tax = 0 in-game; tests use a stand-in rule.
- ~~Q2~~ **Decided:** player-shop command is **`/pintshop`** (permissions `pintecon.pintshop.*`).
- ~~Q3~~ **Decided:** optional per-band cron schedules in the roster; without them, cron is left as written (logged once).
- Later (asked at the checkpoints): prosperity weights, band thresholds, FX starting rates and media, lot prices/rent levels, wage grace, abandonment days, wash thresholds.

## Design decisions you need to make (running list; conservative defaults shipped and flagged in config)

- Prosperity weights (default 0.5 treasury health / 0.3 7-day net flow / 0.2 trade volume) and band cut-offs.
- Restock floor 0.25 / ceiling 1.5.
- ESGUI per-player sell limits are per item per shop, not per town per day. Is that acceptable?
- Modifier cap per scope (default ×0.5 … ×2.0 per scope, ×0.25 … ×4.0 overall).
- **Default item categories** (`categories:` in config): armor, weapons, ore, food, brewing, timber. Edit them to match your shops.
- **Standing trade relations** (`modifiers.standing`): the Providence-armor / Shanty-armor / Aleforge-brewing examples ship **commented out**. Which relations are canon is your call.
- **Modifier push threshold** 0.5% and the hourly cadence: timed modifiers take effect at the next cycle unless staff force a push.
- **Bands shown to staff only.** Players never see "prosperity"; they just feel slower or faster restocks. That's in the pitch's "felt, not explained" spirit. Should a band change also post an alert or Discord message? Currently it only logs.
- **Part 4 (exchange), all placeholder values in `exchange:`:**
  - The media themselves (Shanty Shell, Providence Mark, Aleforge Cask Note as tokens), their materials, and whether Providence/Aleforge should use real non-farmable items (`type: item`) instead.
  - Every mid rate and spread per town. The defaults make cross-town arbitrage *slightly* profitable before tax (e.g. marks Providence → Shanty Town ≈ 1.4%), and unprofitable once a 5% shop tax exists.
  - Limits: 500 per trade, 2000 per player per booth per day; booth float 500 / 500 / 2000; max-stock 10,000.
  - Standard booths pay the town's **shop tax** on exchange trades (the spec's "black market: no tax" implies standard booths are taxed). Turn off by giving a town a 0 rate, or tell me to exempt FX.
  - A booth top-up shortfall is **not** a missed town obligation (it can't push a town into bankruptcy). Till shortfalls still are.
  - Black market: spread 0.30, open chance 25% per hour for 60 minutes, confiscation off (5% when on). Seized buyer payments go to the booth's town; seized items are destroyed.
  - Booths that buy more than they sell turn town Duckets into token stock. There is no automatic "sell excess stock back" — say if you want one.
- **Part 5 (player shops), placeholder values in `player-shops:` and `tax.types.property|licence`:**
  - Lot prices and rents are set per lot by staff. Rent is weekly and in advance; Roto's licence is 250 a month (other towns 0).
  - Grace 3 days; abandonment after 30 days offline; transfer fee 10% of the lot price, paid by the new owner; 1 lot per player.
  - Price guide ×0.5–×3 of the town's shop price; named/enchanted items exempt; no guide for items no town shop sells.
  - Clerk wage 20/day from the owner's **wallet** (the existing wage system), first wage up front; quits 24h past due. Should clerks be paid from the till instead?
  - Shops **sell only** (no "shop buys from players" listings yet). Say if you want buy orders.
  - Player-shop sales are **not** written to `flows`, so they don't move town-shop drift or prosperity (prevents wash trades pumping a town's prosperity). Change if you want them to count.
  - Releasing a lot gives no refund. A transferred shop's chests and contents go to the new owner.
  - A crash between a sale's database write and the next world save can leave the customer charged without the items (the world rolls back, the ledger doesn't). That's a loss, not a dupe; staff can refund from the ledger.
- *(added as Parts land)*

## Pre-test audit of Parts 4-5 (compatibility)

- **Old config.yml files lack the new sections** → startup warning + `config-latest.yml` to copy from.
- **Tokens:** added guards for the crafter block (9 gold-nugget tokens → ingot), villager trades (librarians buy paper) and the creative inventory (middle-click cloning). The Aleforge note's default material is now `FLOWER_BANNER_PATTERN` instead of `PAPER` (villagers and probably the Cigarette plugin use paper).
- **EconomyShopGUI:** startup warning if a token's material is something a roster shop buys (ESGUI might accept a token as the plain item).
- **WorldGuard lots:** PintEcon-made lot regions are raised above overlapping regions and get `use: allow`; linked regions get a `/rg setpriority` hint. Shop-chest clicks run at LOWEST, before WorldGuard, so customers get the shop window without a WorldGuard deny message. WorldGuard doesn't block clicks on NPCs, so clerks work in protected lots.
- **Citizens:** startup warning if a booth NPC is also a roster shopkeeper.
- **Shop window:** re-opening after a purchase or page change is done on the next tick (opening inventories inside a click event can desync the cursor).
- **Discord:** black-market opening times are INFO alerts and go to the webhook. Keep that channel staff-only, or players learn the hours.

## Fixes to earlier behaviour (listed as required)

- **`/balance` StackOverflowError** (after Part 3): the Vault guard now reports Essentials' own provider name, so EssentialsX doesn't route its balance reads back through the guard.
- **Till orphan cleanup** (Part 5): `TillService.retireOrphans` skipped no tills, so it would have swept every player-shop till into its town. It now skips `till:pshop_` accounts.
- **Wage "paid" time** (Part 5): the wage scheduler only recorded "settled" (paid or skipped). It now also tells the player-shop service when a wage was actually *paid*, which clerk staffing needs. No change to how wages are charged.
- `HealthMonitor.checkShop` already reverts a player-owned *roster* till to its town on bankruptcy; under option B player shops aren't roster shops, so their repossession lives in `PlayerShopService.end(…, bankrupt=true)`, which fires the same `ShopBankruptEvent` and canon hooks.

## Checkpoints

Build Part 1 → 2 → 3, commit each, **stop for in-game testing**. Then 4 → 5, commit each, **stop**. Then 6.
