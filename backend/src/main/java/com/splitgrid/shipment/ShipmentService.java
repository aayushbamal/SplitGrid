package com.splitgrid.shipment;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import com.splitgrid.auth.ActorPrincipal;
import com.splitgrid.auth.Role;
import com.splitgrid.command.CommandContext;
import com.splitgrid.command.CommandOutcome;
import com.splitgrid.command.CommandRunner;
import com.splitgrid.command.RequestFingerprint;
import com.splitgrid.common.ApiErrorCode;
import com.splitgrid.common.ApiException;
import com.splitgrid.common.RateLimiterService;
import com.splitgrid.common.ReceiptResponse;
import com.splitgrid.config.AppProperties;
import com.splitgrid.contract.ContractService;
import com.splitgrid.contract.ContractStatus;
import com.splitgrid.contract.MilestoneStatus;
import com.splitgrid.contract.VerificationMode;
import com.splitgrid.ledger.LedgerService;
import com.splitgrid.tools.SeedCommand;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Handles remote physical parcel delivery (`SHIPPED_PARCEL`) lifecycle:
 * - PENDING -> IN_TRANSIT (worker records courier + AWB/tracking number)
 * - IN_TRANSIT -> DELIVERED_PENDING_INSPECTION (admin lab feed or HMAC-signed courier webhook)
 * - IN_TRANSIT -> delivery_status = LOST | RTO (inspection timer never starts; eligible for dispute/refund)
 * - DELIVERED_PENDING_INSPECTION -> RELEASED (client confirm OR deterministic post-expiry auto-release)
 *
 * All money moves reuse CommandRunner (ISOLATION_SERIALIZABLE) and LedgerService unchanged.
 */
@Service
@Profile("!migrate & !seed")
public class ShipmentService {

    private static final ActorPrincipal SYSTEM_ACTOR = new ActorPrincipal(
        SeedCommand.SYSTEM_ID,
        SeedCommand.SYSTEM_EMAIL,
        Role.ADMIN,
        false
    );

    private final JdbcTemplate jdbc;
    private final ContractService contractService;
    private final CommandRunner commandRunner;
    private final LedgerService ledger;
    private final RateLimiterService rateLimiter;
    private final ObjectMapper objectMapper;
    private final AppProperties.ShipmentProps props;

    public ShipmentService(
        JdbcTemplate jdbc,
        ContractService contractService,
        CommandRunner commandRunner,
        LedgerService ledger,
        RateLimiterService rateLimiter,
        ObjectMapper objectMapper,
        AppProperties appProperties
    ) {
        this.jdbc = jdbc;
        this.contractService = contractService;
        this.commandRunner = commandRunner;
        this.ledger = ledger;
        this.rateLimiter = rateLimiter;
        this.objectMapper = objectMapper;
        this.props = appProperties.shipment();
    }

    public CommandOutcome shipMilestone(
        ActorPrincipal actor,
        UUID milestoneId,
        UUID operationId,
        ShipmentDtos.ShipMilestoneRequest req
    ) {
        ContractService.requireRole(actor, Role.WORKER);
        rateLimiter.checkFinancialAllowed(actor.userId().toString());

        String courierName = req.courierName().trim();
        String trackingNumber = req.trackingNumber().trim();
        String dispatchNote = (req.dispatchNote() == null || req.dispatchNote().isBlank())
            ? null
            : req.dispatchNote().trim();

        if (courierName.isEmpty() || courierName.length() > 80) {
            throw new ApiException(ApiErrorCode.INVALID_INPUT, "courierName must be 1 to 80 characters.");
        }
        if (trackingNumber.length() < 3 || trackingNumber.length() > 80) {
            throw new ApiException(ApiErrorCode.INVALID_INPUT, "trackingNumber must be 3 to 80 characters.");
        }
        if (dispatchNote != null && dispatchNote.length() > 500) {
            throw new ApiException(ApiErrorCode.INVALID_INPUT, "dispatchNote must be at most 500 characters.");
        }

        int inspectionWindowSeconds = resolveInspectionWindow(req.inspectionWindowSeconds());

        String path = "/api/v1/milestones/" + milestoneId + "/ship";
        String hash = RequestFingerprint.of("POST", path)
            .field("courierName", courierName)
            .field("trackingNumber", trackingNumber)
            .field("dispatchNote", dispatchNote)
            .field("inspectionWindowSeconds", inspectionWindowSeconds)
            .sha256Hex();

        CommandContext ctx = new CommandContext(actor, operationId, hash, "POST", path);
        return commandRunner.execute(ctx, c -> {
            UUID contractId = contractService.lookupContractIdForMilestone(milestoneId);
            ContractService.LockedContract contract = contractService.lockContractForWorker(contractId, actor.userId());
            ContractService.LockedMilestone milestone = contractService.lockMilestone(milestoneId, contractId);

            if (!ContractStatus.ACTIVE.name().equals(contract.status())) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Contract must be ACTIVE before dispatching a parcel.");
            }
            if (!VerificationMode.SHIPPED_PARCEL.name().equals(milestone.verificationMode())) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Only SHIPPED_PARCEL milestones can be dispatched with tracking.");
            }
            if (!MilestoneStatus.PENDING.name().equals(milestone.status())) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Milestone must be PENDING to dispatch.");
            }

            Timestamp dispatchedTs = jdbc.queryForObject(
                """
                INSERT INTO shipments (
                  milestone_id, courier_name, tracking_number, dispatch_note,
                  shipped_by, dispatched_at, delivery_status, inspection_window_seconds
                )
                VALUES (?, ?, ?, ?, ?, clock_timestamp(), 'IN_TRANSIT', ?)
                RETURNING dispatched_at
                """,
                Timestamp.class,
                milestoneId,
                courierName,
                trackingNumber,
                dispatchNote,
                actor.userId(),
                inspectionWindowSeconds
            );
            if (dispatchedTs == null) {
                throw new IllegalStateException("Failed to insert shipment record.");
            }

            int updated = jdbc.update(
                "UPDATE milestones SET status = 'IN_TRANSIT' WHERE id = ? AND status = 'PENDING'",
                milestoneId
            );
            if (updated != 1) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Milestone state changed concurrently.");
            }

            ledger.recordAudit(actor.userId(), operationId, "SHIPMENT_DISPATCHED", milestoneId);

            return new CommandRunner.CommandResult(200, new ReceiptResponse(
                operationId, contractId, contract.status(),
                milestoneId, MilestoneStatus.IN_TRANSIT.name(),
                null, null, null, null, dispatchedTs.toInstant()
            ));
        });
    }

    public CommandOutcome recordCourierEventAsAdmin(
        ActorPrincipal actor,
        UUID milestoneId,
        UUID operationId,
        ShipmentDtos.CourierEventRequest req
    ) {
        ContractService.requireRole(actor, Role.ADMIN);
        rateLimiter.checkFinancialAllowed(actor.userId().toString());
        String eventId = validateEventId(req.eventId());
        String path = "/api/v1/milestones/" + milestoneId + "/courier-event";
        return applyCourierEvent(actor, milestoneId, operationId, path, eventId, req.status(), null);
    }

    public CommandOutcome processCourierWebhook(byte[] rawBody, String signatureHeader) {
        if (!CourierSignatureVerifier.isConfigured(props.webhookSecret())) {
            throw new ApiException(ApiErrorCode.RETRY_LATER, "Courier webhook secret is not configured.");
        }
        if (!CourierSignatureVerifier.verify(rawBody, signatureHeader, props.webhookSecret())) {
            throw new ApiException(ApiErrorCode.AUTH_REQUIRED, "Invalid or missing courier webhook signature.");
        }

        ShipmentDtos.CourierWebhookPayload payload;
        try {
            payload = objectMapper.readValue(rawBody, ShipmentDtos.CourierWebhookPayload.class);
        } catch (IOException ex) {
            throw new ApiException(ApiErrorCode.INVALID_INPUT, "Malformed courier webhook payload.");
        }
        if (payload.milestoneId() == null || payload.status() == null
            || payload.trackingNumber() == null || payload.trackingNumber().trim().length() < 3
            || payload.trackingNumber().trim().length() > 80) {
            throw new ApiException(ApiErrorCode.INVALID_INPUT, "Invalid courier webhook payload fields.");
        }

        String eventId = validateEventId(payload.eventId());
        String tracking = payload.trackingNumber().trim();
        UUID deterministicOpId = UUID.nameUUIDFromBytes(
            ("splitgrid:courier-event:" + eventId).getBytes(StandardCharsets.UTF_8)
        );
        return applyCourierEvent(
            SYSTEM_ACTOR,
            payload.milestoneId(),
            deterministicOpId,
            "/api/v1/webhooks/courier",
            eventId,
            payload.status(),
            tracking
        );
    }

    private CommandOutcome applyCourierEvent(
        ActorPrincipal actor,
        UUID milestoneId,
        UUID operationId,
        String path,
        String eventId,
        ShipmentEnums.CourierEventStatus targetStatus,
        String expectedTrackingNumber
    ) {
        RequestFingerprint fp = RequestFingerprint.of("POST", path)
            .field("milestoneId", milestoneId)
            .field("eventId", eventId)
            .field("status", targetStatus);
        if (expectedTrackingNumber != null) {
            fp.field("trackingNumber", expectedTrackingNumber);
        }

        CommandContext ctx = new CommandContext(actor, operationId, fp.sha256Hex(), "POST", path);
        return commandRunner.execute(ctx, c -> {
            UUID contractId = contractService.lookupContractIdForMilestone(milestoneId);
            ContractService.LockedContract contract = contractService.lockContract(contractId);
            ContractService.LockedMilestone milestone = contractService.lockMilestone(milestoneId, contractId);

            if (!ContractStatus.ACTIVE.name().equals(contract.status())) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Contract is not ACTIVE.");
            }
            if (!VerificationMode.SHIPPED_PARCEL.name().equals(milestone.verificationMode())) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Milestone does not use SHIPPED_PARCEL verification.");
            }
            if (!MilestoneStatus.IN_TRANSIT.name().equals(milestone.status())) {
                throw new ApiException(
                    ApiErrorCode.STATE_CONFLICT,
                    "Courier events apply only to IN_TRANSIT milestones (current: " + milestone.status() + ")."
                );
            }

            LockedShipment shipment = lockShipment(milestoneId);
            if (expectedTrackingNumber != null && !shipment.trackingNumber().equals(expectedTrackingNumber)) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Tracking number does not match shipment record.");
            }
            if (!ShipmentEnums.DeliveryStatus.IN_TRANSIT.name().equals(shipment.deliveryStatus())) {
                throw new ApiException(
                    ApiErrorCode.STATE_CONFLICT,
                    "Shipment already recorded terminal courier status: " + shipment.deliveryStatus()
                );
            }

            Instant recordedAt;
            String newMilestoneStatus = milestone.status();
            if (targetStatus == ShipmentEnums.CourierEventStatus.DELIVERED) {
                var rows = jdbc.query(
                    """
                    WITH ts AS (SELECT clock_timestamp() AS t)
                    UPDATE shipments s
                    SET delivery_status = 'DELIVERED',
                        last_event_id = ?,
                        delivered_at = ts.t,
                        inspection_expires_at = ts.t + make_interval(secs => s.inspection_window_seconds)
                    FROM ts
                    WHERE s.milestone_id = ?
                      AND s.delivery_status = 'IN_TRANSIT'
                      AND s.confirmed_at IS NULL
                    RETURNING s.delivered_at
                    """,
                    (rs, i) -> rs.getTimestamp("delivered_at").toInstant(),
                    eventId,
                    milestoneId
                );
                if (rows.size() != 1) {
                    throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Shipment state changed concurrently.");
                }
                recordedAt = rows.get(0);

                int msUpdated = jdbc.update(
                    "UPDATE milestones SET status = 'DELIVERED_PENDING_INSPECTION' WHERE id = ? AND status = 'IN_TRANSIT'",
                    milestoneId
                );
                if (msUpdated != 1) {
                    throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Milestone state changed concurrently.");
                }
                newMilestoneStatus = MilestoneStatus.DELIVERED_PENDING_INSPECTION.name();
                ledger.recordAudit(actor.userId(), operationId, "SHIPMENT_DELIVERED", milestoneId);
            } else {
                int updated = jdbc.update(
                    """
                    UPDATE shipments
                    SET delivery_status = ?, last_event_id = ?
                    WHERE milestone_id = ? AND delivery_status = 'IN_TRANSIT' AND confirmed_at IS NULL
                    """,
                    targetStatus.name(),
                    eventId,
                    milestoneId
                );
                if (updated != 1) {
                    throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Shipment state changed concurrently.");
                }
                Timestamp ts = jdbc.queryForObject("SELECT clock_timestamp()", Timestamp.class);
                recordedAt = ts == null ? Instant.now() : ts.toInstant();
                ledger.recordAudit(actor.userId(), operationId, "SHIPMENT_" + targetStatus.name(), milestoneId);
            }

            return new CommandRunner.CommandResult(200, new ReceiptResponse(
                operationId, contractId, contract.status(),
                milestoneId, newMilestoneStatus,
                null, null, null, null, recordedAt
            ));
        });
    }

    public CommandOutcome confirmDelivery(
        ActorPrincipal actor,
        UUID milestoneId,
        UUID operationId,
        ShipmentDtos.ConfirmDeliveryRequest req
    ) {
        ContractService.requireRole(actor, Role.CLIENT);
        rateLimiter.checkFinancialAllowed(actor.userId().toString());
        if (!Boolean.TRUE.equals(req.confirmed())) {
            throw new ApiException(ApiErrorCode.INVALID_INPUT, "Explicit confirmed=true is required to release payment.");
        }

        String path = "/api/v1/milestones/" + milestoneId + "/confirm-delivery";
        String hash = RequestFingerprint.of("POST", path)
            .field("confirmed", true)
            .sha256Hex();

        CommandContext ctx = new CommandContext(actor, operationId, hash, "POST", path);
        return commandRunner.execute(ctx, c -> {
            UUID contractId = contractService.lookupContractIdForMilestone(milestoneId);
            ContractService.LockedContract contract = contractService.lockContractForClient(contractId, actor.userId());
            ContractService.LockedMilestone milestone = contractService.lockMilestone(milestoneId, contractId);

            if (!ContractStatus.ACTIVE.name().equals(contract.status())) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Contract is not ACTIVE.");
            }
            if (!VerificationMode.SHIPPED_PARCEL.name().equals(milestone.verificationMode())) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Use verify with QR proof for IN_PERSON_QR milestones.");
            }
            if (!MilestoneStatus.DELIVERED_PENDING_INSPECTION.name().equals(milestone.status())) {
                throw new ApiException(
                    ApiErrorCode.STATE_CONFLICT,
                    "Milestone must be DELIVERED_PENDING_INSPECTION before confirming delivery (current: " + milestone.status() + ")."
                );
            }

            lockShipment(milestoneId);

            var confirmed = jdbc.query(
                """
                UPDATE shipments
                SET confirmed_at = clock_timestamp(), release_source = 'CLIENT_CONFIRM'
                WHERE milestone_id = ?
                  AND delivery_status = 'DELIVERED'
                  AND confirmed_at IS NULL
                RETURNING confirmed_at
                """,
                (rs, i) -> rs.getTimestamp("confirmed_at").toInstant(),
                milestoneId
            );
            if (confirmed.size() != 1) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Shipment is not eligible for client confirmation.");
            }

            int msUpdated = jdbc.update(
                "UPDATE milestones SET status = 'RELEASED' WHERE id = ? AND status = 'DELIVERED_PENDING_INSPECTION'",
                milestoneId
            );
            if (msUpdated != 1) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Milestone state changed concurrently.");
            }

            UUID escrowAccount = ledger.findEscrowAccountId(contractId);
            UUID workerWallet = ledger.findWalletAccountId(contract.workerId());
            LedgerService.PostingResult posted = ledger.postRelease(
                actor.userId(), operationId, milestoneId, escrowAccount, workerWallet, milestone.amountMinor(), false
            );

            String newContractStatus = contractService.maybeCloseContract(contractId);
            ledger.recordAudit(actor.userId(), operationId, "SHIPMENT_CONFIRMED", milestoneId);

            return new CommandRunner.CommandResult(200, new ReceiptResponse(
                operationId, contractId, newContractStatus,
                milestoneId, MilestoneStatus.RELEASED.name(),
                null, posted.transactionId(), "RELEASE", milestone.amountMinor(), posted.createdAt()
            ));
        });
    }

    /**
     * Deterministic anti-ghosting release triggered only AFTER inspection_expires_at passes
     * with no client confirmation and no dispute. Uses SYSTEM_ID + deterministic UUID per milestone.
     */
    public CommandOutcome autoReleaseExpired(UUID milestoneId) {
        UUID operationId = UUID.nameUUIDFromBytes(
            ("splitgrid:auto-release:" + milestoneId).getBytes(StandardCharsets.UTF_8)
        );
        String path = "/internal/shipments/" + milestoneId + "/auto-release";
        String hash = RequestFingerprint.of("POST", path)
            .field("milestoneId", milestoneId)
            .field("releaseSource", ShipmentEnums.ReleaseSource.AUTO_RELEASE)
            .sha256Hex();

        CommandContext ctx = new CommandContext(SYSTEM_ACTOR, operationId, hash, "POST", path);
        return commandRunner.execute(ctx, c -> {
            UUID contractId = contractService.lookupContractIdForMilestone(milestoneId);
            ContractService.LockedContract contract = contractService.lockContract(contractId);
            ContractService.LockedMilestone milestone = contractService.lockMilestone(milestoneId, contractId);

            if (!ContractStatus.ACTIVE.name().equals(contract.status())) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Contract is not ACTIVE.");
            }
            if (!VerificationMode.SHIPPED_PARCEL.name().equals(milestone.verificationMode())) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Milestone does not use SHIPPED_PARCEL verification.");
            }
            if (!MilestoneStatus.DELIVERED_PENDING_INSPECTION.name().equals(milestone.status())) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Milestone is no longer awaiting inspection.");
            }

            lockShipment(milestoneId);

            var released = jdbc.query(
                """
                WITH ts AS (SELECT clock_timestamp() AS t)
                UPDATE shipments s
                SET confirmed_at = ts.t, release_source = 'AUTO_RELEASE'
                FROM ts
                WHERE s.milestone_id = ?
                  AND s.delivery_status = 'DELIVERED'
                  AND s.confirmed_at IS NULL
                  AND s.inspection_expires_at <= ts.t
                RETURNING s.confirmed_at
                """,
                (rs, i) -> rs.getTimestamp("confirmed_at").toInstant(),
                milestoneId
            );
            if (released.size() != 1) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Inspection window has not expired or shipment already settled.");
            }

            int msUpdated = jdbc.update(
                "UPDATE milestones SET status = 'RELEASED' WHERE id = ? AND status = 'DELIVERED_PENDING_INSPECTION'",
                milestoneId
            );
            if (msUpdated != 1) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Milestone state changed concurrently.");
            }

            UUID escrowAccount = ledger.findEscrowAccountId(contractId);
            UUID workerWallet = ledger.findWalletAccountId(contract.workerId());
            LedgerService.PostingResult posted = ledger.postRelease(
                SYSTEM_ACTOR.userId(), operationId, milestoneId, escrowAccount, workerWallet, milestone.amountMinor(), false
            );

            String newContractStatus = contractService.maybeCloseContract(contractId);
            ledger.recordAudit(SYSTEM_ACTOR.userId(), operationId, "SHIPMENT_AUTO_RELEASED", milestoneId);

            return new CommandRunner.CommandResult(200, new ReceiptResponse(
                operationId, contractId, newContractStatus,
                milestoneId, MilestoneStatus.RELEASED.name(),
                null, posted.transactionId(), "RELEASE", milestone.amountMinor(), posted.createdAt()
            ));
        });
    }

    private LockedShipment lockShipment(UUID milestoneId) {
        var rows = jdbc.query(
            "SELECT milestone_id, tracking_number, delivery_status, last_event_id FROM shipments WHERE milestone_id = ? FOR UPDATE",
            (rs, i) -> new LockedShipment(
                UUID.fromString(rs.getString("milestone_id")),
                rs.getString("tracking_number"),
                rs.getString("delivery_status"),
                rs.getString("last_event_id")
            ),
            milestoneId
        );
        if (rows.isEmpty()) {
            throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Shipment record missing for milestone.");
        }
        return rows.get(0);
    }

    private int resolveInspectionWindow(Long requested) {
        int min = Math.max(1, props.minInspectionWindowSeconds());
        int max = Math.max(min, props.maxInspectionWindowSeconds());
        if (requested == null) {
            return Math.min(max, Math.max(min, props.defaultInspectionWindowSeconds()));
        }
        if (requested < min || requested > max) {
            throw new ApiException(
                ApiErrorCode.INVALID_INPUT,
                "inspectionWindowSeconds must be between " + min + " and " + max + "."
            );
        }
        return requested.intValue();
    }

    private String validateEventId(String raw) {
        String clean = raw == null ? "" : raw.trim();
        if (clean.length() < 3 || clean.length() > 100) {
            throw new ApiException(ApiErrorCode.INVALID_INPUT, "eventId must be 3 to 100 characters.");
        }
        return clean;
    }

    private record LockedShipment(UUID milestoneId, String trackingNumber, String deliveryStatus, String lastEventId) {}
}
