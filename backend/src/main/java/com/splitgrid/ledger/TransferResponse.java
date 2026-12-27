package com.splitgrid.ledger;

import java.time.Instant;
import java.util.UUID;

public record TransferResponse(
    UUID transactionId,
    UUID contractId,
    UUID milestoneId,
    String kind,
    long amountMinor,
    Instant createdAt
) {}
