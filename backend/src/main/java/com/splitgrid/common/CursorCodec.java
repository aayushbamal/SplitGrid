package com.splitgrid.common;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * Opaque cursor encoding (createdAt UTC instant + UUID) for deterministic newest-first pagination.
 */
public final class CursorCodec {

    public record Cursor(Instant createdAt, UUID id) {}

    private CursorCodec() {}

    public static String encode(Instant createdAt, UUID id) {
        String payload = createdAt.toString() + "|" + id.toString();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(StandardCharsets.UTF_8));
    }

    public static Cursor decode(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(raw), StandardCharsets.UTF_8);
            int sep = decoded.indexOf('|');
            if (sep <= 0 || sep == decoded.length() - 1) {
                throw new IllegalArgumentException("Malformed cursor separator");
            }
            Instant ts = Instant.parse(decoded.substring(0, sep));
            UUID id = UUID.fromString(decoded.substring(sep + 1));
            return new Cursor(ts, id);
        } catch (IllegalArgumentException ex) {
            throw new ApiException(ApiErrorCode.INVALID_INPUT, "Invalid pagination cursor.");
        }
    }

    public static int normalizeLimit(Integer limit) {
        if (limit == null) {
            return 20;
        }
        if (limit < 1 || limit > 100) {
            throw new ApiException(ApiErrorCode.INVALID_INPUT, "limit must be between 1 and 100.");
        }
        return limit;
    }
}
