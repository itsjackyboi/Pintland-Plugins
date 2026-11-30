package com.pintland.econ.health;

import com.pintland.econ.treasury.EconomyRecords.AlertLevel;

/**
 * Where health alerts go. On the server: console, admins in-game, the alerts table,
 * Discord, Bukkit events and canon commands (AlertService). In tests: a recorder.
 */
public interface AlertSink {

    void alert(AlertLevel level, String account, String message);

    /** A town has gone bankrupt - the canon-event trigger. */
    void townBankrupt(String town, String reason);

    /** A shop has gone bankrupt; {@code revertedFromPlayer} if a player owned it and it is now a town shop again. */
    void shopBankrupt(String section, String town, boolean revertedFromPlayer);
}
