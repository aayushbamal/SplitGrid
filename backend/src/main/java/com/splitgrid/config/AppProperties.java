package com.splitgrid.config;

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

    public record RateLimitProps(int loginPerMinute, int proofPerMinute, int financialPerMinute) {}

    public record CommandProps(int maxAttempts, long budgetMillis, List<Long> backoffCapsMillis) {}

    public record ProofProps(long ttlSeconds) {}

    public record ShipmentProps(
        int defaultInspectionWindowSeconds,
        int minInspectionWindowSeconds,
        int maxInspectionWindowSeconds,
        boolean autoReleaseEnabled,
        long autoReleasePollMillis,
        String webhookSecret
    ) {}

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
