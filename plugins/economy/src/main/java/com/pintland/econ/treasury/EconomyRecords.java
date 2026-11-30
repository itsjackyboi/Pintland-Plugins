package com.pintland.econ.treasury;

/** Plain data records stored alongside the ledger (accounts, flows, alerts). */
public final class EconomyRecords {

    private EconomyRecords() {
    }

    /** Account kinds; see {@link com.pintland.econ.account.AccountKinds} for the id prefixes. */
    public enum Kind { TOWN, TILL, RESERVE, FX, BANK, ESCROW, INSURE, COMPANY }

    public enum OwnerType { TOWN, PLAYER, NONE }

    public enum Status { OK, BANKRUPT }

    /**
     * Who an account belongs to and its standing.
     *
     * @param town    the town it belongs to (a till's town; a town's own id; null for the reserve)
     * @param ownerId town id or player UUID, per ownerType. Player-owned tills are a later feature;
     *                when one goes bankrupt it reverts to ownerType TOWN.
     */
    public record AccountMeta(String id, Kind kind, String town, OwnerType ownerType, String ownerId,
                              Status status, long statusSince, String note) {

        public AccountMeta withStatus(Status s, long since, String n) {
            return new AccountMeta(id, kind, town, ownerType, ownerId, s, since, n);
        }

        public AccountMeta withOwner(OwnerType type, String owner) {
            return new AccountMeta(id, kind, town, type, owner, status, statusSince, note);
        }
    }

    /** One completed shop trade. qty is positive for player buys, negative for player sells. */
    public record Flow(long ts, String section, String town, String material, int qty, long priceCents, String player) {
    }

    public enum AlertLevel { INFO, WATCH, WARNING, CRITICAL, BANKRUPT, LEAK }

    public record Alert(long id, long ts, AlertLevel level, String account, String message) {
    }
}
