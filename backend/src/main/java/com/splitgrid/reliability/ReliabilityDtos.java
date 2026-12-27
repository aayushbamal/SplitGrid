package com.splitgrid.reliability;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class ReliabilityDtos {

    private ReliabilityDtos() {}

    public record EndpointStatus(String name, boolean reachable) {}

    public record MetricsResponse(
        Instant observedAt,
        List<EndpointStatus> endpoints,
        long retries,
        long replays,
        long unknownOutcomes
    ) {}

    public record ReconciliationCounts(
        int Q1,
        int Q2,
        int Q3,
        int Q4,
        int Q5,
        int Q6
    ) {
        public int total() {
            return Q1 + Q2 + Q3 + Q4 + Q5 + Q6;
        }

        public Map<String, Integer> asMap() {
            return Map.of("Q1", Q1, "Q2", Q2, "Q3", Q3, "Q4", Q4, "Q5", Q5, "Q6", Q6);
        }
    }

    public record ReconciliationReport(
        Instant checkedAt,
        int violationCount,
        ReconciliationCounts counts
    ) {}
}
