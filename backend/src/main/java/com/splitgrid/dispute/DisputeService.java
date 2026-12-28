package com.splitgrid.dispute;

import com.splitgrid.auth.ActorPrincipal;
import com.splitgrid.auth.Role;
import com.splitgrid.command.CommandContext;
import com.splitgrid.command.CommandOutcome;
import com.splitgrid.command.CommandRunner;
import com.splitgrid.command.RequestFingerprint;
import com.splitgrid.common.ApiErrorCode;
import com.splitgrid.common.ApiException;
import com.splitgrid.common.CursorCodec;
import com.splitgrid.common.PageResponse;
import com.splitgrid.common.RateLimiterService;
import com.splitgrid.common.ReceiptResponse;
import com.splitgrid.contract.ContractService;
import com.splitgrid.contract.ContractStatus;
import com.splitgrid.contract.MilestoneStatus;
import com.splitgrid.ledger.LedgerService;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("!migrate & !seed")
public class DisputeService {

    private final JdbcTemplate jdbc;
    private final ContractService contractService;
    private final CommandRunner commandRunner;
    private final LedgerService ledger;
    private final RateLimiterService rateLimiter;

    public DisputeService(
        JdbcTemplate jdbc,
        ContractService contractService,
        CommandRunner commandRunner,
        LedgerService ledger,
        RateLimiterService rateLimiter
    ) {
        this.jdbc = jdbc;
        this.contractService = contractService;
        this.commandRunner = commandRunner;
        this.ledger = ledger;
        this.rateLimiter = rateLimiter;
    }

    public CommandOutcome open(
        ActorPrincipal actor,
        UUID milestoneId,
        UUID operationId,
        DisputeDtos.OpenDisputeRequest req
    ) {
        if (actor.role() == Role.ADMIN) {
            throw new ApiException(ApiErrorCode.FORBIDDEN, "Only contract participants may open a dispute.");
        }
        rateLimiter.checkFinancialAllowed(actor.userId().toString());

        String details = req.details().trim();
        if (details.isEmpty() || details.length() > 500) {
            throw new ApiException(ApiErrorCode.INVALID_INPUT, "details must be 1 to 500 characters.");
        }

        String path = "/api/v1/milestones/" + milestoneId + "/dispute";
        String hash = RequestFingerprint.of("POST", path)
            .field("reason", req.reason())
            .field("details", details)
            .sha256Hex();

        CommandContext ctx = new CommandContext(actor, operationId, hash, "POST", path);
        return commandRunner.execute(ctx, c -> {
            UUID contractId = contractService.lookupContractIdForMilestone(milestoneId);
            ContractService.LockedContract contract = contractService.lockContract(contractId);
            if (!contract.clientId().equals(actor.userId()) && !contract.workerId().equals(actor.userId())) {
                throw new ApiException(ApiErrorCode.NOT_FOUND, "Milestone not found.");
            }
            ContractService.LockedMilestone milestone = contractService.lockMilestone(milestoneId, contractId);

            if (!ContractStatus.ACTIVE.name().equals(contract.status())) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Contract is not ACTIVE.");
            }
            boolean disputable = MilestoneStatus.SUBMITTED.name().equals(milestone.status())
                || MilestoneStatus.IN_TRANSIT.name().equals(milestone.status())
                || MilestoneStatus.DELIVERED_PENDING_INSPECTION.name().equals(milestone.status());
            if (!disputable) {
                throw new ApiException(
                    ApiErrorCode.STATE_CONFLICT,
                    "Only SUBMITTED, IN_TRANSIT, or DELIVERED_PENDING_INSPECTION milestones can be disputed."
                );
            }

            // Revoke any unused delivery proof in canonical lock order (contract -> milestone -> proof -> dispute).
            jdbc.update(
                """
                UPDATE delivery_proofs
                SET revoked_at = clock_timestamp()
                WHERE milestone_id = ? AND consumed_at IS NULL AND revoked_at IS NULL
                """,
                milestoneId
            );

            int msUpdated = jdbc.update(
                """
                UPDATE milestones
                SET status = 'DISPUTED'
                WHERE id = ? AND status IN ('SUBMITTED', 'IN_TRANSIT', 'DELIVERED_PENDING_INSPECTION')
                """,
                milestoneId
            );
            if (msUpdated != 1) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Milestone state changed concurrently.");
            }

            UUID disputeId = UUID.randomUUID();
            DisputeEnums.Queue queue = req.reason().routeToQueue();
            Timestamp openedTs = jdbc.queryForObject(
                """
                INSERT INTO disputes (id, milestone_id, opened_by, reason, details, queue, status, opened_at)
                VALUES (?, ?, ?, ?, ?, ?, 'OPEN', clock_timestamp())
                RETURNING opened_at
                """,
                Timestamp.class,
                disputeId,
                milestoneId,
                actor.userId(),
                req.reason().name(),
                details,
                queue.name()
            );

            ledger.recordAudit(actor.userId(), operationId, "DISPUTE_OPENED", disputeId);

            return new CommandRunner.CommandResult(201, new ReceiptResponse(
                operationId, contractId, contract.status(),
                milestoneId, MilestoneStatus.DISPUTED.name(),
                disputeId, null, null, null, openedTs.toInstant()
            ));
        });
    }

    @Transactional(readOnly = true)
    public PageResponse<DisputeDtos.DisputeResponse> list(
        ActorPrincipal actor,
        String statusParam,
        Integer limitParam,
        String cursorParam
    ) {
        ContractService.requireRole(actor, Role.ADMIN);
        String effectiveStatus = (statusParam == null || statusParam.isBlank()) ? "OPEN" : statusParam.trim().toUpperCase();
        if (!"OPEN".equals(effectiveStatus) && !"RESOLVED".equals(effectiveStatus)) {
            throw new ApiException(ApiErrorCode.INVALID_INPUT, "status must be OPEN or RESOLVED.");
        }

        int limit = CursorCodec.normalizeLimit(limitParam);
        CursorCodec.Cursor cursor = CursorCodec.decode(cursorParam);

        StringBuilder sql = new StringBuilder("""
            SELECT d.id, m.contract_id, d.milestone_id, d.reason, d.details, d.queue, d.status,
                   d.opened_at, d.decision, d.resolution_note, d.resolved_at
            FROM disputes d
            JOIN milestones m ON m.id = d.milestone_id
            WHERE d.status = ?
            """);
        List<Object> args = new ArrayList<>();
        args.add(effectiveStatus);

        if (cursor != null) {
            sql.append(" AND (d.opened_at < ? OR (d.opened_at = ? AND d.id < ?)) ");
            Timestamp ts = Timestamp.from(cursor.createdAt());
            args.add(ts);
            args.add(ts);
            args.add(cursor.id());
        }
        sql.append(" ORDER BY d.opened_at DESC, d.id DESC LIMIT ? ");
        args.add(limit + 1);

        List<DisputeDtos.DisputeResponse> rows = jdbc.query(
            sql.toString(),
            (rs, i) -> new DisputeDtos.DisputeResponse(
                UUID.fromString(rs.getString("id")),
                UUID.fromString(rs.getString("contract_id")),
                UUID.fromString(rs.getString("milestone_id")),
                rs.getString("reason"),
                rs.getString("details"),
                rs.getString("queue"),
                rs.getString("status"),
                rs.getTimestamp("opened_at").toInstant(),
                rs.getString("decision"),
                rs.getString("resolution_note"),
                rs.getTimestamp("resolved_at") == null ? null : rs.getTimestamp("resolved_at").toInstant()
            ),
            args.toArray()
        );

        String nextCursor = null;
        if (rows.size() > limit) {
            rows = rows.subList(0, limit);
            DisputeDtos.DisputeResponse last = rows.get(rows.size() - 1);
            nextCursor = CursorCodec.encode(last.openedAt(), last.id());
        }
        return new PageResponse<>(rows, nextCursor);
    }

    public CommandOutcome resolve(
        ActorPrincipal actor,
        UUID disputeId,
        UUID operationId,
        DisputeDtos.ResolveDisputeRequest req
    ) {
        ContractService.requireRole(actor, Role.ADMIN);
        rateLimiter.checkFinancialAllowed(actor.userId().toString());

        String note = req.resolutionNote().trim();
        if (note.isEmpty() || note.length() > 500) {
            throw new ApiException(ApiErrorCode.INVALID_INPUT, "resolutionNote must be 1 to 500 characters.");
        }

        String path = "/api/v1/disputes/" + disputeId + "/resolve";
        String hash = RequestFingerprint.of("POST", path)
            .field("decision", req.decision())
            .field("resolutionNote", note)
            .sha256Hex();

        CommandContext ctx = new CommandContext(actor, operationId, hash, "POST", path);
        return commandRunner.execute(ctx, c -> {
            var ref = jdbc.query(
                """
                SELECT d.milestone_id, m.contract_id
                FROM disputes d
                JOIN milestones m ON m.id = d.milestone_id
                WHERE d.id = ?
                """,
                (rs, i) -> new UUID[]{
                    UUID.fromString(rs.getString("milestone_id")),
                    UUID.fromString(rs.getString("contract_id"))
                },
                disputeId
            );
            if (ref.isEmpty()) {
                throw new ApiException(ApiErrorCode.NOT_FOUND, "Dispute not found.");
            }
            UUID milestoneId = ref.get(0)[0];
            UUID contractId = ref.get(0)[1];

            // Canonical lock order: contract -> milestone -> dispute -> accounts
            ContractService.LockedContract contract = contractService.lockContract(contractId);
            ContractService.LockedMilestone milestone = contractService.lockMilestone(milestoneId, contractId);
            var disputeRows = jdbc.query(
                "SELECT status FROM disputes WHERE id = ? FOR UPDATE",
                (rs, i) -> rs.getString("status"),
                disputeId
            );
            if (disputeRows.isEmpty()) {
                throw new ApiException(ApiErrorCode.NOT_FOUND, "Dispute not found.");
            }
            if (!DisputeEnums.Status.OPEN.name().equals(disputeRows.get(0))) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Dispute is already resolved.");
            }
            if (!MilestoneStatus.DISPUTED.name().equals(milestone.status())) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Milestone is not in DISPUTED state.");
            }

            int disputeUpdated = jdbc.update(
                """
                UPDATE disputes
                SET status = 'RESOLVED',
                    decision = ?,
                    resolved_by = ?,
                    resolution_note = ?,
                    resolved_at = clock_timestamp()
                WHERE id = ? AND status = 'OPEN'
                """,
                req.decision().name(),
                actor.userId(),
                note,
                disputeId
            );
            if (disputeUpdated != 1) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Dispute state changed concurrently.");
            }

            String newMilestoneStatus = req.decision() == DisputeEnums.Decision.RELEASE
                ? MilestoneStatus.RELEASED.name()
                : MilestoneStatus.REFUNDED.name();
            int msUpdated = jdbc.update(
                "UPDATE milestones SET status = ? WHERE id = ? AND status = 'DISPUTED'",
                newMilestoneStatus,
                milestoneId
            );
            if (msUpdated != 1) {
                throw new IllegalStateException("Expected 1 milestone updated from DISPUTED.");
            }

            UUID escrowAccount = ledger.findEscrowAccountId(contractId);
            LedgerService.PostingResult posted;
            if (req.decision() == DisputeEnums.Decision.RELEASE) {
                UUID workerWallet = ledger.findWalletAccountId(contract.workerId());
                posted = ledger.postRelease(
                    actor.userId(), operationId, milestoneId, 0,
                    escrowAccount, workerWallet, milestone.amountMinor()
                );
            } else {
                UUID clientWallet = ledger.findWalletAccountId(contract.clientId());
                posted = ledger.postRefund(
                    actor.userId(), operationId, milestoneId,
                    escrowAccount, clientWallet, milestone.amountMinor()
                );
            }

            String newContractStatus = contractService.maybeCloseContract(contractId);
            ledger.recordAudit(actor.userId(), operationId, "DISPUTE_RESOLVED_" + req.decision().name(), disputeId);
            Instant recordedAt = posted.createdAt();

            return new CommandRunner.CommandResult(200, new ReceiptResponse(
                operationId, contractId, newContractStatus,
                milestoneId, newMilestoneStatus,
                disputeId, posted.transactionId(), req.decision().name(),
                milestone.amountMinor(), recordedAt
            ));
        });
    }
}
