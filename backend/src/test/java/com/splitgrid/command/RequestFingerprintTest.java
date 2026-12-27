package com.splitgrid.command;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RequestFingerprintTest {

    @Test
    void producesDeterministicSha256Hex() {
        UUID workerId = UUID.fromString("00000000-0000-4000-8000-000000000002");
        String h1 = RequestFingerprint.of("POST", "/api/v1/contracts")
            .field("workerId", workerId)
            .field("title", "Market delivery")
            .field("totalMinor", 1_000_000L)
            .orderedList("milestones", List.of("300000|A|" + Instant.parse("2030-01-02T10:00:00Z")))
            .sha256Hex();
        String h2 = RequestFingerprint.of("post", "/api/v1/contracts")
            .field("workerId", workerId)
            .field("title", "Market delivery")
            .field("totalMinor", 1_000_000L)
            .orderedList("milestones", List.of("300000|A|" + Instant.parse("2030-01-02T10:00:00Z")))
            .sha256Hex();
        assertThat(h1).isEqualTo(h2).hasSize(64);
    }

    @Test
    void detectsChangedFieldOrArrayOrder() {
        String a = RequestFingerprint.of("POST", "/api/v1/contracts")
            .orderedList("milestones", List.of("300000|A", "400000|B"))
            .sha256Hex();
        String b = RequestFingerprint.of("POST", "/api/v1/contracts")
            .orderedList("milestones", List.of("400000|B", "300000|A"))
            .sha256Hex();
        assertThat(a).isNotEqualTo(b);
    }

    @Test
    void distinguishesTokenDigests() {
        String d1 = RequestFingerprint.sha256Hex("token-one");
        String d2 = RequestFingerprint.sha256Hex("token-two");
        String h1 = RequestFingerprint.of("POST", "/api/v1/milestones/x/verify")
            .field("tokenDigest", d1).field("confirmed", true).sha256Hex();
        String h2 = RequestFingerprint.of("POST", "/api/v1/milestones/x/verify")
            .field("tokenDigest", d2).field("confirmed", true).sha256Hex();
        assertThat(h1).isNotEqualTo(h2);
    }
}
