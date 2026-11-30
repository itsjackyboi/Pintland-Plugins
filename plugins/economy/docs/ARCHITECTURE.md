# PintEcon architecture

## Module map

| Package | Responsibility | Key classes |
|---|---|---|
| `treasury` | Accounts, balances (long cents), the audit ledger, SQLite storage | `TreasuryService` (the only public money API), `SqliteTreasuryStore`, `EconomyStateStore`, `LedgerType` |
| `account` | What kind of account an id is (`reserve`, town, `till:`, `fx:`, reserved `bank:`/`escrow:`/`insure:`/`company:`) | `AccountKinds` |
| `guard` | Fixed money supply: genesis, auditor, leak absorption, mint/burn; the Vault guard every other plugin pays through | `SupplyService`, `GuardedEconomy`, `PaymentContext`, `CallerResolver` |
| `till` | Shop tills (finite shop cash), sweeps, the ESGUI trade lifecycle | `TillService`, `ShopTradeCoordinator` |
| `tax` | Transaction tax (rates, quote/settle) | `TaxPolicy`, `TaxEngine`, `TaxCalculator` (rounding is the owner's TODO), `EsguiTaxListener` |
| `health` | Health levels, bankruptcy, alerts, canon hooks | `HealthMonitor`, `HealthRules`, `AlertService` |
| `pricing` | Isles-wide drift; ESGUI volatility profiles | `GlobalDrift`, `Volatility` |
| `prosperity` | Town prosperity index → restock band (Tier 3b P2) | `Prosperity`, `ProsperityService` |
| `modifier` | Price modifiers, categories, price composition, price history (Tier 3b P3) | `ModifierRegistry`, `PriceComposer`, `Categories`, `MarketStore` |
| `roster` | Town shop rosters → ESGUI files, shopkeepers, arbitrage scan | `RosterLoader`, `RosterService`, `EsguiShopWriter`, `ArbitrageCheck` |
| `wage`, `toll` | NPC wages; WorldGuard tolls | `WageScheduler`, `TollListener` |
| `exchange` | Currency exchange: media (tokens / plain items), rates, booths (`exchange.yml`), black market (Tier 3b P4) | `ExchangeService` (pure money logic), `BoothRegistry`, `TokenFactory`, `TokenGuard`, `ExchangeStore` |
| `pshop` | Player-owned shops: lots, chest-backed listings, shop window, clerks, rent/licence, escrow (Tier 3b P5) | `PlayerShopService` (pure money logic), `PlayerShopStore`, `ContainerIndex`, `ContainerGuard`, `ShopGui`, `ShopWorld` |
| `time` | Economy time (12-hour display, daily boundaries) for new schedulers | `CalendarClock` |
| `api` | Read-only view for other plugins and the dashboard | `PintEconAPI` |
| `dashboard/` (separate jar) | GM web dashboard, read-only | `DashboardPlugin`, `WebServer`, `SnapshotBuilder` |

**Price pipeline:** roster base × `GlobalDrift` factor (stored in `price_factors`, pure drift) × `PriceComposer` modifier product (capped) → written by `EsguiShopWriter` → ESGUI Premium's local dynamic pricing on top. Restock timers are scaled by the town's prosperity band at the same push.

## Flow of funds (fixed supply)

Every movement is a transfer. Only `SupplyService.mint/burn` change the total. "Faucet" = money reaching players; "sink" = money leaving players.

| Flow | From → To | Ledger type | Recurring? | Faucet / sink for players |
|---|---|---|---|---|
| Genesis | (created once) → reserve | SEED | one-time | — |
| Town starting balance | reserve → town | SEED | one-time per town | — |
| Till opening cash | town → till | TOPUP | one-time per shop | — |
| New-player stipend | reserve → player | STIPEND | per new player | faucet |
| Admin deposit / withdraw | reserve ↔ town | ADMIN | ad hoc | — |
| Player buys at a town shop | player → till (via guard) | TRADE | per trade | sink |
| Player sells to a town shop | till → player (via guard) | TRADE | per trade | faucet |
| Shop tax | till → town | TAX | per trade | (inside the trade price) |
| Till surplus | till → town | SWEEP | hourly | — |
| Till top-up | town → till | TOPUP | hourly | — |
| Road toll / docking fee | player → town | TOLL | per crossing | sink |
| NPC wage (player payer) | player → town | WAGE | per interval | sink |
| NPC wage (town payer) | town → town | WAGE | per interval | — |
| Other plugin pays a player (Dice win, quest) | reserve → player (via guard) | GUARD | ad hoc | faucet |
| Other plugin charges a player | player → reserve (via guard) | GUARD | ad hoc | sink |
| Leak absorbed by the auditor | reserve ± | LEAK | when detected | (corrects outside leaks) |
| Monetary policy | created/destroyed in an account | MINT / BURN | deliberate | — |
| Player buys a medium at a booth | player → fx:booth | FX | per trade | sink |
| Player sells a medium at a booth | fx:booth → player | FX | per trade | faucet |
| Exchange spread + tax (standard booths) | fx:booth → town | FX | per trade | (inside the trade price) |
| Booth float top-up / surplus | town ↔ fx:booth | TOPUP / SWEEP | hourly | — |
| Black-market funding / drain | reserve ↔ fx:booth | ADMIN | deliberate (GM) | — |
| Confiscated payment (off by default) | fx:booth → town | FX | rare | — |
| Booth removed | fx:booth → town (black market: reserve) | SWEEP | one-time | — |
| Lot purchase (price + first rent + first licence) | player → shop till → town | LOT / RENT / LICENCE | one-time | sink |
| Rent / licence | shop till (topped up from the owner's wallet if short) → town | RENT / LICENCE | per period | sink |
| Player-shop sale | customer → shop till; tax till → town | TRADE / TAX | per trade | transfer between players |
| Clerk wage | owner → town | WAGE | per interval | sink |
| Owner collects takings | shop till → owner | PAYOUT | ad hoc / hourly while online | faucet for the owner |
| Shop ends (released, abandoned, repossessed, closed) | shop till → owner (if Vault refuses: → escrow:pshop_<owner> → owner on claim) | PAYOUT | one-time | — |
| Shop transfer fee | new owner → town | LOT | one-time | sink |
| *Informant tip / Merchant's Ledger (Part 6)* | *player → town* | *INTEL* | *per purchase* | *sink* |

Italics = planned in later Parts of Tier 3b; the rows are updated as each Part lands.

**Exchange media are items, not money.** Issuing tokens into a booth's stock (`/pintecon exchange stock`) never changes M2. A standard booth's cash moves at the mid rate (it keeps mid × qty when a player buys and pays mid × qty when a player sells), so its town earns exactly the spread. A booth that buys more than it sells turns its town's Duckets into token stock; that shows on the dashboard and is bounded by `max-stock`, the daily limits and the float.
