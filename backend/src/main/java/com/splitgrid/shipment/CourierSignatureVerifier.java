package com.splitgrid.shipment;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Constant-time HMAC-SHA256 webhook signature verifier (header format: sha256=<64 hex chars>).
 * Fail-closed when secret is null or blank.
 */
public final class CourierSignatureVerifier {

    private static final String PREFIX = "sha256=";
    private static final String HMAC_ALG = "HmacSHA256";

    private CourierSignatureVerifier() {}

    public static boolean isConfigured(String secret) {
        return secret != null && !secret.isBlank();
    }

    public static String sign(byte[] rawBody, String secret) {
        if (!isConfigured(secret)) {
            throw new IllegalStateException("Webhook secret is not configured.");
        }
        try {
            Mac mac = Mac.getInstance(HMAC_ALG);
            mac.init(new SecretKeySpec(secret.trim().getBytes(StandardCharsets.UTF_8), HMAC_ALG));
            byte[] digest = mac.doFinal(rawBody);
            return PREFIX + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException | InvalidKeyException ex) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256.", ex);
        }
    }

    public static boolean verify(byte[] rawBody, String signatureHeader, String secret) {
        if (!isConfigured(secret) || rawBody == null || signatureHeader == null) {
            return false;
        }
        String trimmed = signatureHeader.trim().toLowerCase();
        if (!trimmed.startsWith(PREFIX) || trimmed.length() != PREFIX.length() + 64) {
            return false;
        }
        String expected = sign(rawBody, secret);
        return MessageDigest.isEqual(
            expected.getBytes(StandardCharsets.UTF_8),
            trimmed.getBytes(StandardCharsets.UTF_8)
        );
    }
}
