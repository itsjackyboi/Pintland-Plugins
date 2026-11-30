package com.pintland.econ.treasury;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.OptionalLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SqliteTreasuryStoreTest {

    @TempDir
    Path dir;
    SqliteTreasuryStore store;

    @BeforeEach
    void open() throws Exception {
        store = new SqliteTreasuryStore(dir.resolve("test.db"));
        store.open();
        store.ensureTown("aleforge", 10_000, "test");
        store.ensureTown("roto_kaiishi", 0, "test");
    }

    @AfterEach
    void close() {
        store.close();
    }

    @Test
    void seedOnlyOnce() throws Exception {
        assertFalse(store.ensureTown("aleforge", 999_999, "test"));
        assertEquals(10_000, store.balance("aleforge").getAsLong());
        List<LedgerEntry> log = store.recent("aleforge", 10);
        assertEquals(1, log.size());
        assertEquals(LedgerType.SEED, log.get(0).type());
    }

    @Test
    void neverGoesNegative() throws Exception {
        assertEquals(OptionalLong.of(4_000), store.apply("aleforge", -6_000, LedgerType.ADMIN, "a", "t"));
        assertTrue(store.apply("aleforge", -4_001, LedgerType.ADMIN, "b", "t").isEmpty());
        assertEquals(4_000, store.balance("aleforge").getAsLong());
        // the refused withdrawal left no ledger row
        assertEquals(2, store.recent("aleforge", 10).size());
    }

    @Test
    void unknownTownIsRefused() throws Exception {
        assertTrue(store.apply("vodkonia", 100, LedgerType.ADMIN, "x", "t").isEmpty());
        assertTrue(store.balance("vodkonia").isEmpty());
    }

    @Test
    void transferIsAtomic() throws Exception {
        assertEquals(OptionalLong.of(7_500), store.transfer("aleforge", "roto_kaiishi", 2_500, LedgerType.WAGE, "w", "t"));
        assertEquals(2_500, store.balance("roto_kaiishi").getAsLong());

        // can't afford: nothing moves on either side
        assertTrue(store.transfer("roto_kaiishi", "aleforge", 9_999, LedgerType.WAGE, "w", "t").isEmpty());
        assertEquals(2_500, store.balance("roto_kaiishi").getAsLong());
        assertEquals(7_500, store.balance("aleforge").getAsLong());

        // unknown recipient: payer untouched
        assertTrue(store.transfer("aleforge", "vodkonia", 100, LedgerType.WAGE, "w", "t").isEmpty());
        assertEquals(7_500, store.balance("aleforge").getAsLong());
    }

    @Test
    void ledgerReconcilesWithBalance() throws Exception {
        store.apply("aleforge", 1_234, LedgerType.TOLL, "toll", "p");
        store.apply("aleforge", -234, LedgerType.ADMIN, "x", "p");
        long sum = store.recent("aleforge", 100).stream().mapToLong(LedgerEntry::delta).sum();
        assertEquals(store.balance("aleforge").getAsLong(), sum);
    }

    @Test
    void wageClockPersists() throws Exception {
        assertTrue(store.wageLastSettled(12).isEmpty());
        store.setWageLastSettled(12, 1_000);
        store.setWageLastSettled(12, 2_000);
        assertEquals(2_000, store.wageLastSettled(12).getAsLong());
        store.close();

        store = new SqliteTreasuryStore(dir.resolve("test.db"));
        store.open();
        assertEquals(2_000, store.wageLastSettled(12).getAsLong());
        store.clearWageState(12);
        assertTrue(store.wageLastSettled(12).isEmpty());
    }
}
