package com.splitgrid.dispute;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public final class DisputeDtos {

    private DisputeDtos() {}

    public record OpenDisputeRequest(
        @NotNull DisputeEnums.Reason reason,
        @NotBlank @Size(max = 500) String details
    ) {}

    public record ResolveDisputeRequest(
        @NotNull DisputeEnums.Decision decision,
        @NotBlank @Size(max = 500) String resolutionNote
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DisputeResponse(
        UUID id,
        UUID contractId,
        UUID milestoneId,
        String reason,
        String details,
        String queue,
        String status,
        Instant openedAt,
        String decision,
        String resolutionNote,
        Instant resolvedAt
    ) {}
}
