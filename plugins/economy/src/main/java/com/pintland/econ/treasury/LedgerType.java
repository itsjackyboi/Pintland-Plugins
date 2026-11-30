package com.pintland.econ.treasury;

/**
 * Why money moved. Stored as text in the ledger, so new values can be added
 * (LOAN, INTEREST, CONTRACT, ...) without a schema change.
 */
public enum LedgerType {
    /** Initial funding when an account or the money supply is first created. */
    SEED,
    /** Manual admin move (with a fixed supply: to/from the Isles Reserve). */
    ADMIN,
    /** Shop transaction tax. */
    TAX,
    /** Road toll or docking fee. */
    TOLL,
    /** NPC wage. */
    WAGE,
    /** Account-to-account movement not covered by another type. */
    TRANSFER,
    /** A player bought from / sold to a shop: money moved between the player and the shop's till. */
    TRADE,
    /** A till's surplus above its max, swept into the town treasury. */
    SWEEP,
    /** A till topped up from the town treasury. */
    TOPUP,
    /** Starting money for a new player, paid from the reserve. */
    STIPEND,
    /** Another plugin paid or charged a player through Vault; balanced against the reserve. */
    GUARD,
    /** The auditor found money created/destroyed outside PintEcon and the reserve absorbed it. */
    LEAK,
    /** Deliberate change to the money supply (/pintecon supply mint|burn). */
    MINT,
    BURN,
    /** Currency exchange: a player traded Duckets with an exchange booth (Tier 3b). */
    FX,
    /** Rent / property tax on a player shop lot. */
    RENT,
    /** A licence fee (e.g. Roto's flat merchant licence instead of sales tax). */
    LICENCE,
    /** Buying a shop lot (paid to the town). */
    LOT,
    /** Paid for market intelligence: informant tips, the Merchant's Ledger. */
    INTEL,
    /** A shop owner collecting their till's takings into their wallet. */
    PAYOUT
}
