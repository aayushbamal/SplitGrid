package com.splitgrid.common;

import java.util.List;

/**
 * Checked integer paise arithmetic matching ARCHITECTURE.md and DATABASE_SCHEMA.md.
 * Currency is always simulated INR (1 INR = 100 paise). Never uses floating-point math.
 */
public final class MoneyUtils {

    public static final long MIN_AMOUNT_MINOR = 1L;
    public static final long MAX_AMOUNT_MINOR = 100_000_000L; // ₹10,00,000.00
    public static final String CURRENCY = "INR";

    private MoneyUtils() {}

    public static void requireValidAmount(long amountMinor, String fieldName) {
        if (amountMinor < MIN_AMOUNT_MINOR || amountMinor > MAX_AMOUNT_MINOR) {
            throw new ApiException(
                ApiErrorCode.INVALID_INPUT,
                fieldName + " must be between " + MIN_AMOUNT_MINOR + " and " + MAX_AMOUNT_MINOR + " paise."
            );
        }
    }

    public static long checkedSum(List<Long> amounts) {
        long total = 0L;
        for (Long amount : amounts) {
            if (amount == null) {
                throw new ApiException(ApiErrorCode.INVALID_INPUT, "Milestone amount is required.");
            }
            requireValidAmount(amount, "amountMinor");
            try {
                total = Math.addExact(total, amount);
            } catch (ArithmeticException ex) {
                throw new ApiException(ApiErrorCode.INVALID_INPUT, "Milestone total overflows safe integer range.");
            }
        }
        requireValidAmount(total, "totalMinor");
        return total;
    }

    public static long checkedAdd(long a, long b) {
        return Math.addExact(a, b);
    }

    public static long checkedSubtract(long a, long b) {
        long result = Math.subtractExact(a, b);
        if (result < 0L) {
            throw new IllegalStateException("Resulting balance cannot be negative.");
        }
        return result;
    }
}
