package com.splitgrid.common;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

public final class UuidUtils {

    private static final Pattern CANONICAL_UUID = Pattern.compile(
        "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$"
    );
    private static final Pattern CANONICAL_UUID_V4 = Pattern.compile(
        "^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$"
    );

    private UuidUtils() {}

    public static UUID requireUuidV4Header(String rawHeader) {
        if (rawHeader == null || rawHeader.isBlank()) {
            throw new ApiException(ApiErrorCode.KEY_REQUIRED, "Idempotency-Key header (UUID v4) is required.");
        }
        String normalized = rawHeader.trim().toLowerCase();
        if (!CANONICAL_UUID_V4.matcher(normalized).matches()) {
            throw new ApiException(ApiErrorCode.INVALID_INPUT, "Idempotency-Key must be a canonical UUID v4.");
        }
        return UUID.fromString(normalized);
    }

    public static Optional<UUID> tryParseUuidV4(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String normalized = raw.trim().toLowerCase();
        if (!CANONICAL_UUID_V4.matcher(normalized).matches()) {
            return Optional.empty();
        }
        return Optional.of(UUID.fromString(normalized));
    }

    public static UUID parseCanonical(String raw, String fieldName) {
        if (raw == null || !CANONICAL_UUID.matcher(raw.trim().toLowerCase()).matches()) {
            throw new ApiException(ApiErrorCode.INVALID_INPUT, fieldName + " must be a canonical UUID.");
        }
        return UUID.fromString(raw.trim().toLowerCase());
    }
}
