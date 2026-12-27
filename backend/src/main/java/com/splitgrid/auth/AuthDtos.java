package com.splitgrid.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public final class AuthDtos {

    private AuthDtos() {}

    public record LoginRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Size(min = 1, max = 128) String password
    ) {}

    public record SessionResponse(
        String accessToken,
        Instant expiresAt,
        UUID userId,
        Role role
    ) {}

    public record WalletResponse(
        UUID accountId,
        long balanceMinor,
        String currency
    ) {}
}
