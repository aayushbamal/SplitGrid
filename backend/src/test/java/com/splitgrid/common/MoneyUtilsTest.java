package com.splitgrid.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MoneyUtilsTest {

    @ParameterizedTest
    @ValueSource(longs = {1L, 300_000L, 400_000L, 1_000_000L, 100_000_000L})
    void acceptsValidPaiseAmounts(long amount) {
        MoneyUtils.requireValidAmount(amount, "amountMinor");
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L, -100_000L, 100_000_001L})
    void rejectsOutOfRangeAmounts(long amount) {
        assertThatThrownBy(() -> MoneyUtils.requireValidAmount(amount, "amountMinor"))
            .isInstanceOf(ApiException.class)
            .extracting(e -> ((ApiException) e).code())
            .isEqualTo(ApiErrorCode.INVALID_INPUT);
    }

    @Test
    void sumsMarketDeliveryMilestonesExactly() {
        long sum = MoneyUtils.checkedSum(List.of(300_000L, 400_000L, 300_000L));
        assertThat(sum).isEqualTo(1_000_000L);
    }

    @Test
    void rejectsOverflowingSum() {
        assertThatThrownBy(() -> MoneyUtils.checkedSum(List.of(Long.MAX_VALUE, 1L)))
            .isInstanceOf(ApiException.class);
    }

    @Test
    void rejectsNegativeSubtractResult() {
        assertThatThrownBy(() -> MoneyUtils.checkedSubtract(100L, 101L))
            .isInstanceOf(IllegalStateException.class);
    }
}
