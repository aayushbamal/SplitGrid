package com.splitgrid.proof;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.UUID;

public final class ProofDtos {

    private ProofDtos() {}

    public record ProofResponse(
        UUID milestoneId,
        String token,
        Instant expiresAt
    ) {}

    public record VerifyMilestoneRequest(
        @NotBlank String token,
        @NotNull Boolean confirmed
    ) {}
}
