package com.splitgrid.shipment;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class CourierSignatureVerifierTest {

    private static final String SECRET = "test-courier-webhook-secret-key-012345";
    private static final byte[] PAYLOAD = "{\"eventId\":\"evt-1\",\"status\":\"DELIVERED\"}"
        .getBytes(StandardCharsets.UTF_8);

    @Test
    void verifiesValidHmacSha256Signature() {
        String sig = CourierSignatureVerifier.sign(PAYLOAD, SECRET);
        assertThat(sig).startsWith("sha256=").hasSize(71);
        assertThat(CourierSignatureVerifier.verify(PAYLOAD, sig, SECRET)).isTrue();
        assertThat(CourierSignatureVerifier.verify(PAYLOAD, sig.toUpperCase(), SECRET)).isTrue();
    }

    @Test
    void rejectsTamperedPayloadOrWrongSecretOrMissingPrefix() {
        String sig = CourierSignatureVerifier.sign(PAYLOAD, SECRET);
        byte[] tampered = "{\"eventId\":\"evt-1\",\"status\":\"LOST\"}".getBytes(StandardCharsets.UTF_8);

        assertThat(CourierSignatureVerifier.verify(tampered, sig, SECRET)).isFalse();
        assertThat(CourierSignatureVerifier.verify(PAYLOAD, sig, "different-secret")).isFalse();
        assertThat(CourierSignatureVerifier.verify(PAYLOAD, sig.substring(7), SECRET)).isFalse();
        assertThat(CourierSignatureVerifier.verify(PAYLOAD, null, SECRET)).isFalse();
    }

    @Test
    void failsClosedWhenSecretUnconfigured() {
        assertThat(CourierSignatureVerifier.isConfigured("")).isFalse();
        assertThat(CourierSignatureVerifier.isConfigured("   ")).isFalse();
        assertThat(CourierSignatureVerifier.isConfigured(null)).isFalse();
        assertThat(CourierSignatureVerifier.verify(PAYLOAD, "sha256=" + "a".repeat(64), "")).isFalse();
    }
}
