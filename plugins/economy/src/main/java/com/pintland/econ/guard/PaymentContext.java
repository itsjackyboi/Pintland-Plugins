package com.pintland.econ.guard;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Tells the Vault guard which PintEcon account is on the other side of a player's
 * payment. During an EconomyShopGUI trade that's the shop's till; otherwise the
 * guard falls back to the Isles Reserve.
 *
 * A context is only valid during the server tick it was set in. ESGUI fires
 * PreTransactionEvent, moves the money and fires PostTransactionEvent all in one
 * tick, so a context left behind by a trade that never finished can't redirect an
 * unrelated payment (a casino win, a quest reward) into a shop's till later.
 */
public final class PaymentContext {

    private record Ctx(String account, long tick, String label) {
    }

    private final Map<UUID, Ctx> active = new ConcurrentHashMap<>();
    private final LongSupplier currentTick;

    public PaymentContext(LongSupplier currentTick) {
        this.currentTick = currentTick;
    }

    public void set(UUID player, String account, String label) {
        active.put(player, new Ctx(account, currentTick.getAsLong(), label));
    }

    public void clear(UUID player) {
        active.remove(player);
    }

    /** The account a payment for this player should be balanced against right now, if any. */
    public Optional<String> account(UUID player) {
        Ctx c = player == null ? null : active.get(player);
        if (c == null) {
            return Optional.empty();
        }
        if (c.tick() != currentTick.getAsLong()) {
            active.remove(player);
            return Optional.empty();
        }
        return Optional.of(c.account());
    }

    public Optional<String> label(UUID player) {
        Ctx c = player == null ? null : active.get(player);
        return c == null ? Optional.empty() : Optional.of(c.label());
    }
}
