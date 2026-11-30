package com.pintland.econ.money;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MoneyTest {

    @Test
    void parsesWholeAndFractionalAmounts() {
        assertEquals(1200, Money.parse("12"));
        assertEquals(1250, Money.parse("12.5"));
        assertEquals(1235, Money.parse("12.345"));   // half-up
        assertEquals(123456, Money.parse("1,234.56"));
        assertEquals(0, Money.parse("0"));
    }

    @Test
    void rejectsGarbageAndNegatives() {
        assertEquals(-1, Money.parse("-5"));
        assertEquals(-1, Money.parse("abc"));
        assertEquals(-1, Money.parse(""));
        assertEquals(-1, Money.parse(null));
    }

    @Test
    void doubleRoundTripHasNoDrift() {
        // 0.1 + 0.2 != 0.3 in binary floating point; cents keep it exact.
        long cents = Money.fromDouble(0.1) + Money.fromDouble(0.2);
        assertEquals(30, cents);
        assertEquals(0.3, Money.toDouble(cents));
        assertEquals(1005, Money.fromDouble(10.045)); // BigDecimal.valueOf avoids 10.0449999...
    }

    @Test
    void formats() {
        assertEquals("1,234.50", Money.format(123450));
        assertEquals("1234.50", Money.plain(123450));
    }
}
