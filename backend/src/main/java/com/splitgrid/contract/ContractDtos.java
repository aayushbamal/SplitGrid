package com.splitgrid.contract;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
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
        @NotNull Instant dueAt,
        VerificationMode verificationMode,
        Long inspectionWindowSeconds
    ) {
        @JsonCreator
        public MilestoneInput(
            @JsonProperty("amountMinor") Long amountMinor,
            @JsonProperty("criteria") String criteria,
            @JsonProperty("dueAt") Instant dueAt,
            @JsonProperty("verificationMode") VerificationMode verificationMode,
            @JsonProperty("inspectionWindowSeconds") Long inspectionWindowSeconds
        ) {
            this.amountMinor = amountMinor;
            this.criteria = criteria;
            this.dueAt = dueAt;
            this.verificationMode = verificationMode;
            this.inspectionWindowSeconds = inspectionWindowSeconds;
        }

        public MilestoneInput(Long amountMinor, String criteria, Instant dueAt, VerificationMode verificationMode) {
            this(amountMinor, criteria, dueAt, verificationMode, null);
        }

        public MilestoneInput(Long amountMinor, String criteria, Instant dueAt) {
            this(amountMinor, criteria, dueAt, null, null);
        }

        public VerificationMode effectiveVerificationMode() {
            return verificationMode == null ? VerificationMode.IN_PERSON_QR : verificationMode;
        }
    }

    public record CreateContractRequest(
        @NotNull UUID workerId,
        @NotBlank @Size(max = 100) String title,
        @NotNull Long totalMinor,
        @NotEmpty @Size(min = 1, max = 10) List<@Valid MilestoneInput> milestones
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ShipmentSummary(
        String courierName,
        String trackingNumber,
        String dispatchNote,
        String deliveryStatus,
        Instant dispatchedAt,
        Instant deliveredAt,
        Instant inspectionExpiresAt,
        int inspectionWindowSeconds,
        Instant confirmedAt,
        String releaseSource
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MilestoneResponse(
        UUID id,
        int position,
        String criteria,
        long amountMinor,
        Instant dueAt,
        String status,
        String verificationMode,
        Integer inspectionWindowSeconds,
        UUID disputeId,
        ShipmentSummary shipment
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
