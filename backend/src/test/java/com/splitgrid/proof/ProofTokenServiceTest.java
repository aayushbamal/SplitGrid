package com.splitgrid.proof;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ProofTokenServiceTest {

    private final ProofTokenService service = new ProofTokenService();

    @Test
    void generates43CharBase64UrlTokenAndRoundTripsViaZxingQr() throws Exception {
        String token = service.generateToken();
        assertThat(token).hasSize(43).matches("^[A-Za-z0-9_-]{43}$");
        assertThat(service.isValidFormat(token)).isTrue();
        assertThat(service.isValidFormat("https://evil.example/steal")).isFalse();
        assertThat(service.isValidFormat(token + "=")).isFalse();

        byte[] png = QrCodeHelper.encodePng(token, 256);
        assertThat(png).isNotEmpty();
        assertThat(QrCodeHelper.decodePng(png)).isEqualTo(token);
    }

    @Test
    void digestNeverEqualsRawToken() {
        String token = service.generateToken();
        String digest = service.digest(token);
        assertThat(digest).hasSize(64).isNotEqualTo(token);
    }
}
