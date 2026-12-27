package com.splitgrid.contract;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ContractDtos {

    private ContractDtos() {}

    public record EmptyRequest() {}

    public record MilestoneInput(
        @NotNull Long amountMinor,
        @NotBlank @Size(max = 500) String criteria,
        @NotNull Instant dueAt
    ) {}

    public record CreateContractRequest(
        @NotNull UUID workerId,
        @NotBlank @Size(max = 100) String title,
        @NotNull Long totalMinor,
        @NotEmpty @Size(min = 1, max = 10) List<@Valid MilestoneInput> milestones
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MilestoneResponse(
        UUID id,
        int position,
        String criteria,
        long amountMinor,
        Instant dueAt,
        String status,
        UUID disputeId
    ) {}

    public record ContractResponse(
        UUID id,
        UUID clientId,
        UUID workerId,
        String title,
        String status,
        long totalMinor,
        long escrowMinor,
        Instant createdAt,
        List<MilestoneResponse> milestones
    ) {}
}
