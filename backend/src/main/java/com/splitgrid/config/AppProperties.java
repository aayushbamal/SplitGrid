package com.splitgrid.config;

import com.splitgrid.common.ApiErrorCode;
import com.splitgrid.common.ApiException;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
    FlywayProps flyway,
    JwtProps jwt,
    RateLimitProps rateLimit,
    CommandProps command,
    ProofProps proof,
    ShipmentProps shipment,
    ProbeProps probes,
    ReconciliationProps reconciliation,
    OutboxProps outbox,
    ChaosProps chaos,
    MigrationProps migration,
    SeedProps seed
) {
    public record FlywayProps(boolean validateOnBoot, String validationUrl) {}

    public record JwtProps(
        String issuer,
        String audience,
        String keyId,
        String signingKey,
        long ttlSeconds,
        long maxClockSkewSeconds
    ) {}

    public record RateLimitProps(
        int loginPerMinute,
        int proofPerMinute,
        int financialPerMinute,
        int webhookPerMinute
    ) {}

    public record CommandProps(int maxAttempts, long budgetMillis, List<Long> backoffCapsMillis) {}

    public record ProofProps(long ttlSeconds) {}

    public record ShipmentProps(
        int defaultInspectionWindowSeconds,
        int minInspectionWindowSeconds,
        int maxInspectionWindowSeconds,
        boolean allowShortInspection,
        boolean autoReleaseEnabled,
        long autoReleasePollMillis,
        String webhookSecret
    ) {
        public static final int SAFE_DEFAULT_MIN_SECONDS = 86_400; // 24 hours

        public int effectiveMinWindowSeconds() {
            int configured = Math.max(1, minInspectionWindowSeconds);
            return allowShortInspection ? configured : Math.max(SAFE_DEFAULT_MIN_SECONDS, configured);
        }

        public int resolveInspectionWindow(Long requested) {
            int min = effectiveMinWindowSeconds();
            int max = Math.max(min, maxInspectionWindowSeconds);
            if (requested == null) {
                return Math.min(max, Math.max(min, defaultInspectionWindowSeconds));
            }
            if (requested < min || requested > max) {
                throw new ApiException(
                    ApiErrorCode.INVALID_INPUT,
                    "inspectionWindowSeconds must be between " + min + " and " + max
                        + (allowShortInspection
                            ? "."
                            : " (shorter demo windows require SHIPMENT_ALLOW_SHORT_INSPECTION=true).")
                );
            }
            return requested.intValue();
        }
    }

    public record ProbeProps(String hosts, int connectTimeoutMillis) {}

    public record ReconciliationProps(boolean scheduleEnabled, long fixedDelayMillis) {}

    public record OutboxProps(boolean enabled, long pollDelayMillis, long maxBackoffSeconds) {}

    public record ChaosProps(boolean enabled, String signalDir, long barrierMaxWaitMillis) {}

    public record MigrationProps(String jdbcUrl, String user, String password) {}

    public record SeedProps(
        String jdbcUrl,
        String user,
        String password,
        String clientPassword,
        String workerPassword,
        String adminPassword,
        String otherPassword
    ) {}
}
