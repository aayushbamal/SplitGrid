package com.splitgrid.proof;

import com.splitgrid.command.RequestFingerprint;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Generates and digests single-use delivery proof tokens per SECURITY.md:
 * 32 bytes from SecureRandom, base64url encoded without padding (43 characters).
 * Only SHA-256 hex digest is persisted in delivery_proofs.
 */
@Service
public class ProofTokenService {

    public static final int TOKEN_BYTES = 32;
    private static final Pattern TOKEN_FORMAT = Pattern.compile("^[A-Za-z0-9_-]{43}$");

    private final SecureRandom secureRandom = new SecureRandom();

    public String generateToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public boolean isValidFormat(String token) {
        return token != null && TOKEN_FORMAT.matcher(token).matches();
    }

    public String digest(String token) {
        return RequestFingerprint.sha256Hex(token);
    }
}
