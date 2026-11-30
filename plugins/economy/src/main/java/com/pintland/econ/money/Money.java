package com.pintland.econ.money;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Duckets are stored and computed as whole hundredths ("cents") in a {@code long}.
 * Doubles only appear at the Vault boundary, so repeated taxes and tolls never
 * accumulate floating-point drift in treasury balances or M2 totals.
 */
public final class Money {

    public static final int SCALE = 2;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private Money() {
    }

    /** Parses user input like "12", "12.5" or "12.345" (rounded half-up). Returns -1 if invalid or negative. */
    public static long parse(String input) {
        if (input == null || input.isBlank()) {
            return -1;
        }
        try {
            BigDecimal value = new BigDecimal(input.trim().replace(",", ""));
            if (value.signum() < 0) {
                return -1;
            }
            return value.setScale(SCALE, RoundingMode.HALF_UP).movePointRight(SCALE).longValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            return -1;
        }
    }

    /** Converts a Vault/YAML double to cents, rounding half-up (BigDecimal.valueOf avoids binary-fraction surprises). */
    public static long fromDouble(double amount) {
        return BigDecimal.valueOf(amount).setScale(SCALE, RoundingMode.HALF_UP).movePointRight(SCALE).longValue();
    }

    /**
     * Converts with an explicit direction. Prices a player PAYS are rounded up (CEILING) and
     * prices a player RECEIVES are rounded down (FLOOR), so nobody gains fractions of a cent.
     */
    public static long fromDouble(double amount, RoundingMode mode) {
        return BigDecimal.valueOf(amount).setScale(SCALE, mode).movePointRight(SCALE).longValue();
    }

    public static double toDouble(long cents) {
        return BigDecimal.valueOf(cents).divide(HUNDRED).doubleValue();
    }

    /** "1,234.50" */
    public static String format(long cents) {
        return String.format("%,.2f", BigDecimal.valueOf(cents).movePointLeft(SCALE));
    }

    /** Plain "1234.50" for YAML/logs that will be parsed again. */
    public static String plain(long cents) {
        return BigDecimal.valueOf(cents).movePointLeft(SCALE).toPlainString();
    }
}
