package com.splitgrid.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.splitgrid.config.AppProperties;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class RateLimiterServiceTest {

    private AppProperties props() {
        return new AppProperties(
            new AppProperties.FlywayProps(false, ""),
            new AppProperties.JwtProps("i", "a", "k", "x".repeat(32), 900, 30),
            new AppProperties.RateLimitProps(5, 20, 120),
            new AppProperties.CommandProps(4, 8000, List.of(50L, 100L, 200L)),
            new AppProperties.ProofProps(120),
            new AppProperties.ShipmentProps(172800, 10, 604800, false, 5000, ""),
            new AppProperties.ProbeProps("", 1000),
            new AppProperties.ReconciliationProps(false, 5000),
            new AppProperties.OutboxProps(false, 2000, 60),
            new AppProperties.ChaosProps(false, "", 3000),
            new AppProperties.MigrationProps("", "", ""),
            new AppProperties.SeedProps("", "", "", "", "", "", "")
        );
    }

    @Test
    void blocksSixthLoginAttemptWithinMinuteAndSetsRetryAfter() {
        Clock fixed = Clock.fixed(Instant.parse("2030-01-01T00:00:10Z"), ZoneOffset.UTC);
        RateLimiterService limiter = new RateLimiterService(props(), fixed);
        for (int i = 0; i < 5; i++) {
            limiter.checkLoginAllowed("client@example.test", "127.0.0.1");
        }
        assertThatThrownBy(() -> limiter.checkLoginAllowed("client@example.test", "127.0.0.1"))
            .isInstanceOf(ApiException.class)
            .satisfies(e -> {
                ApiException ex = (ApiException) e;
                assertThat(ex.code()).isEqualTo(ApiErrorCode.RATE_LIMITED);
                assertThat(ex.retryAfterSeconds()).isGreaterThan(0);
            });
    }
}
