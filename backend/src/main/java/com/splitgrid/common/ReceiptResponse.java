package com.splitgrid.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ReceiptResponse(
    UUID operationId,
    UUID contractId,
    String contractStatus,
    UUID milestoneId,
    String milestoneStatus,
    UUID disputeId,
    UUID transactionId,
    String kind,
    Long amountMinor,
    Instant recordedAt
) {}
