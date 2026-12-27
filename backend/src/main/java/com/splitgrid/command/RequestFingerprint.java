package com.splitgrid.command;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * Canonical SHA-256 request fingerprinter matching ARCHITECTURE.md step 2.
 * Includes HTTP method, concrete path, and normalized typed fields in fixed order.
 * Never includes bearer credentials or raw QR tokens (callers pass SHA-256 token digest).
 */
public final class RequestFingerprint {

    private final StringBuilder canonical = new StringBuilder();

    private RequestFingerprint(String method, String path) {
        append("method", method.toUpperCase());
        append("path", path);
    }

    public static RequestFingerprint of(String method, String path) {
        return new RequestFingerprint(method, path);
    }

    public RequestFingerprint field(String name, String value) {
        append(name, value == null ? "<null>" : value);
        return this;
    }

    public RequestFingerprint field(String name, UUID value) {
        append(name, value == null ? "<null>" : value.toString());
        return this;
    }

    public RequestFingerprint field(String name, long value) {
        append(name, Long.toString(value));
        return this;
    }

    public RequestFingerprint field(String name, boolean value) {
        append(name, Boolean.toString(value));
        return this;
    }

    public RequestFingerprint field(String name, Instant value) {
        append(name, value == null ? "<null>" : value.toString());
        return this;
    }

    public RequestFingerprint field(String name, Enum<?> value) {
        append(name, value == null ? "<null>" : value.name());
        return this;
    }

    public RequestFingerprint orderedList(String name, List<String> encodedItems) {
        append(name + ".len", Integer.toString(encodedItems.size()));
        for (int i = 0; i < encodedItems.size(); i++) {
            append(name + "[" + i + "]", encodedItems.get(i));
        }
        return this;
    }

    public String sha256Hex() {
        return sha256Hex(canonical.toString());
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private void append(String key, String value) {
        byte[] kb = key.getBytes(StandardCharsets.UTF_8);
        byte[] vb = value.getBytes(StandardCharsets.UTF_8);
        canonical.append(kb.length).append(':').append(key)
            .append('=').append(vb.length).append(':').append(value).append('\n');
    }
}
