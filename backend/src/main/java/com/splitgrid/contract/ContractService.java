package com.splitgrid.contract;

import com.splitgrid.auth.ActorPrincipal;
import com.splitgrid.auth.Role;
import com.splitgrid.command.CommandContext;
import com.splitgrid.command.CommandOutcome;
import com.splitgrid.command.CommandRunner;
import com.splitgrid.command.RequestFingerprint;
import com.splitgrid.common.ApiErrorCode;
import com.splitgrid.common.ApiException;
import com.splitgrid.common.CursorCodec;
import com.splitgrid.common.MoneyUtils;
import com.splitgrid.common.PageResponse;
import com.splitgrid.common.RateLimiterService;
import com.splitgrid.common.ReceiptResponse;
import com.splitgrid.config.AppProperties;
import com.splitgrid.ledger.LedgerService;
import java.sql.Timestamp;
import java.time.Clock;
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
public class ContractService {

    private final JdbcTemplate jdbc;
    private final CommandRunner commandRunner;
    private final LedgerService ledger;
    private final RateLimiterService rateLimiter;
    private final AppProperties.ShipmentProps shipmentProps;
    private final Clock clock;

    public ContractService(
        JdbcTemplate jdbc,
        CommandRunner commandRunner,
        LedgerService ledger,
        RateLimiterService rateLimiter,
        AppProperties appProperties,
        Clock clock
    ) {
        this.jdbc = jdbc;
        this.commandRunner = commandRunner;
        this.ledger = ledger;
        this.rateLimiter = rateLimiter;
        this.shipmentProps = appProperties.shipment();
        this.clock = clock;
    }

    public CommandOutcome create(ActorPrincipal actor, UUID operationId, ContractDtos.CreateContractRequest req) {
        requireRole(actor, Role.CLIENT);
        rateLimiter.checkFinancialAllowed(actor.userId().toString());

        String trimmedTitle = req.title().trim();
        if (trimmedTitle.isEmpty() || trimmedTitle.length() > 100) {
            throw new ApiException(ApiErrorCode.INVALID_INPUT, "title must be 1 to 100 non-blank characters.");
        }
        MoneyUtils.requireValidAmount(req.totalMinor(), "totalMinor");

        List<Long> amounts = new ArrayList<>();
        List<String> normalizedMilestones = new ArrayList<>();
        List<ContractDtos.MilestoneInput> cleaned = new ArrayList<>();

        for (ContractDtos.MilestoneInput m : req.milestones()) {
            String criteria = m.criteria().trim();
            if (criteria.isEmpty() || criteria.length() > 500) {
                throw new ApiException(ApiErrorCode.INVALID_INPUT, "Milestone criteria must be 1 to 500 characters.");
            }
            MoneyUtils.requireValidAmount(m.amountMinor(), "amountMinor");
            VerificationMode mode = m.effectiveVerificationMode();
            Long lockedWindow = null;
            if (mode == VerificationMode.SHIPPED_PARCEL) {
                lockedWindow = (long) shipmentProps.resolveInspectionWindow(m.inspectionWindowSeconds());
            } else if (m.inspectionWindowSeconds() != null) {
                throw new ApiException(
                    ApiErrorCode.INVALID_INPUT,
                    "inspectionWindowSeconds is only allowed for SHIPPED_PARCEL milestones."
                );
            }
            amounts.add(m.amountMinor());
            cleaned.add(new ContractDtos.MilestoneInput(m.amountMinor(), criteria, m.dueAt(), mode, lockedWindow));
            String modeSuffix = mode == VerificationMode.IN_PERSON_QR
                ? ""
                : "|" + mode.name() + "|" + lockedWindow;
            normalizedMilestones.add(m.amountMinor() + "|" + criteria + "|" + m.dueAt().toString() + modeSuffix);
        }

        long sum = MoneyUtils.checkedSum(amounts);
        if (sum != req.totalMinor()) {
            throw new ApiException(ApiErrorCode.INVALID_INPUT, "Sum of milestone amounts must equal totalMinor exactly.");
        }
        if (req.workerId().equals(actor.userId())) {
            throw new ApiException(ApiErrorCode.INVALID_INPUT, "Worker must be different from client.");
        }

        String hash = RequestFingerprint.of("POST", "/api/v1/contracts")
            .field("workerId", req.workerId())
            .field("title", trimmedTitle)
            .field("totalMinor", req.totalMinor())
            .orderedList("milestones", normalizedMilestones)
            .sha256Hex();

        CommandContext ctx = new CommandContext(actor, operationId, hash, "POST", "/api/v1/contracts");
        return commandRunner.execute(ctx, c -> {
            // Validate future dueAt only on first execution (not on idempotent replays).
            Instant now = clock.instant();
            for (ContractDtos.MilestoneInput m : cleaned) {
                if (!m.dueAt().isAfter(now)) {
                    throw new ApiException(ApiErrorCode.INVALID_INPUT, "Milestone dueAt must be in the future.");
                }
            }

            // Ensure target worker exists, is enabled, and has role WORKER.
            var workers = jdbc.query(
                "SELECT id FROM users WHERE id = ? AND role = 'WORKER' AND enabled = TRUE",
                (rs, i) -> rs.getString(1),
                req.workerId()
            );
            if (workers.isEmpty()) {
                throw new ApiException(ApiErrorCode.INVALID_INPUT, "workerId does not refer to an enabled worker.");
            }

            UUID contractId = UUID.randomUUID();
            Timestamp createdTs = jdbc.queryForObject(
                """
                INSERT INTO contracts (id, client_id, worker_id, title, total_minor, status, created_at)
                VALUES (?, ?, ?, ?, ?, 'CREATED', clock_timestamp())
                RETURNING created_at
                """,
                Timestamp.class,
                contractId,
                actor.userId(),
                req.workerId(),
                trimmedTitle,
                req.totalMinor()
            );

            UUID escrowId = UUID.randomUUID();
            int escrowRows = jdbc.update(
                """
                INSERT INTO accounts (id, owner_id, contract_id, kind, opening_minor, balance_minor)
                VALUES (?, NULL, ?, 'ESCROW', 0, 0)
                """,
                escrowId,
                contractId
            );
            if (escrowRows != 1) {
                throw new IllegalStateException("Failed to create contract escrow account.");
            }

            for (int i = 0; i < cleaned.size(); i++) {
                ContractDtos.MilestoneInput m = cleaned.get(i);
                Integer windowSec = m.inspectionWindowSeconds() == null
                    ? null
                    : m.inspectionWindowSeconds().intValue();
                int mRows = jdbc.update(
                    """
                    INSERT INTO milestones (
                      id, contract_id, position, amount_minor, criteria, due_at, status,
                      verification_mode, inspection_window_seconds
                    )
                    VALUES (?, ?, ?, ?, ?, ?, 'PENDING', ?, ?)
                    """,
                    UUID.randomUUID(),
                    contractId,
                    i + 1,
                    m.amountMinor(),
                    m.criteria(),
                    Timestamp.from(m.dueAt()),
                    m.effectiveVerificationMode().name(),
                    windowSec
                );
                if (mRows != 1) {
                    throw new IllegalStateException("Failed to insert milestone " + (i + 1));
                }
            }

            ledger.recordAudit(actor.userId(), operationId, "CONTRACT_CREATED", contractId);

            ReceiptResponse receipt = new ReceiptResponse(
                operationId,
                contractId,
                ContractStatus.CREATED.name(),
                null,
                null,
                null,
                null,
                null,
                null,
                createdTs.toInstant()
            );
            return new CommandRunner.CommandResult(201, receipt);
        });
    }

    @Transactional(readOnly = true)
    public PageResponse<ContractDtos.ContractResponse> list(
        ActorPrincipal actor,
        Integer limitParam,
        String cursorParam
    ) {
        if (actor.role() == Role.ADMIN) {
            throw new ApiException(ApiErrorCode.FORBIDDEN, "Use disputes or transactions views as admin.");
        }
        int limit = CursorCodec.normalizeLimit(limitParam);
        CursorCodec.Cursor cursor = CursorCodec.decode(cursorParam);

        StringBuilder sql = new StringBuilder("""
            SELECT c.id, c.client_id, c.worker_id, c.title, c.status, c.total_minor,
                   a.balance_minor AS escrow_minor, c.created_at
            FROM contracts c
            JOIN accounts a ON a.contract_id = c.id AND a.kind = 'ESCROW'
            WHERE (c.client_id = ? OR c.worker_id = ?)
            """);
        List<Object> args = new ArrayList<>();
        args.add(actor.userId());
        args.add(actor.userId());

        if (cursor != null) {
            sql.append(" AND (c.created_at < ? OR (c.created_at = ? AND c.id < ?)) ");
            Timestamp ts = Timestamp.from(cursor.createdAt());
            args.add(ts);
            args.add(ts);
            args.add(cursor.id());
        }
        sql.append(" ORDER BY c.created_at DESC, c.id DESC LIMIT ? ");
        args.add(limit + 1);

        List<ContractRow> headers = jdbc.query(
            sql.toString(),
            (rs, i) -> new ContractRow(
                UUID.fromString(rs.getString("id")),
                UUID.fromString(rs.getString("client_id")),
                UUID.fromString(rs.getString("worker_id")),
                rs.getString("title"),
                rs.getString("status"),
                rs.getLong("total_minor"),
                rs.getLong("escrow_minor"),
                rs.getTimestamp("created_at").toInstant()
            ),
            args.toArray()
        );

        String nextCursor = null;
        if (headers.size() > limit) {
            headers = headers.subList(0, limit);
            ContractRow last = headers.get(headers.size() - 1);
            nextCursor = CursorCodec.encode(last.createdAt(), last.id());
        }

        List<ContractDtos.ContractResponse> items = new ArrayList<>(headers.size());
        for (ContractRow h : headers) {
            items.add(new ContractDtos.ContractResponse(
                h.id(), h.clientId(), h.workerId(), h.title(), h.status(),
                h.totalMinor(), h.escrowMinor(), h.createdAt(), loadMilestones(h.id())
            ));
        }
        return new PageResponse<>(items, nextCursor);
    }

    @Transactional(readOnly = true)
    public ContractDtos.ContractResponse get(ActorPrincipal actor, UUID contractId) {
        var rows = jdbc.query(
            """
            SELECT c.id, c.client_id, c.worker_id, c.title, c.status, c.total_minor,
                   a.balance_minor AS escrow_minor, c.created_at
            FROM contracts c
            JOIN accounts a ON a.contract_id = c.id AND a.kind = 'ESCROW'
            WHERE c.id = ?
            """,
            (rs, i) -> new ContractRow(
                UUID.fromString(rs.getString("id")),
                UUID.fromString(rs.getString("client_id")),
                UUID.fromString(rs.getString("worker_id")),
                rs.getString("title"),
                rs.getString("status"),
                rs.getLong("total_minor"),
                rs.getLong("escrow_minor"),
                rs.getTimestamp("created_at").toInstant()
            ),
            contractId
        );
        if (rows.isEmpty()) {
            throw new ApiException(ApiErrorCode.NOT_FOUND, "Contract not found.");
        }
        ContractRow h = rows.get(0);
        if (actor.role() == Role.ADMIN) {
            Integer disputeCount = jdbc.queryForObject(
                """
                SELECT COUNT(*) FROM disputes d
                JOIN milestones m ON m.id = d.milestone_id
                WHERE m.contract_id = ?
                """,
                Integer.class,
                contractId
            );
            if (disputeCount == null || disputeCount == 0) {
                throw new ApiException(ApiErrorCode.NOT_FOUND, "Contract not found.");
            }
        } else if (!h.clientId().equals(actor.userId()) && !h.workerId().equals(actor.userId())) {
            throw new ApiException(ApiErrorCode.NOT_FOUND, "Contract not found.");
        }

        return new ContractDtos.ContractResponse(
            h.id(), h.clientId(), h.workerId(), h.title(), h.status(),
            h.totalMinor(), h.escrowMinor(), h.createdAt(), loadMilestones(h.id())
        );
    }

    public CommandOutcome accept(ActorPrincipal actor, UUID contractId, UUID operationId) {
        requireRole(actor, Role.WORKER);
        rateLimiter.checkFinancialAllowed(actor.userId().toString());
        String path = "/api/v1/contracts/" + contractId + "/accept";
        String hash = RequestFingerprint.of("POST", path).sha256Hex();
        CommandContext ctx = new CommandContext(actor, operationId, hash, "POST", path);

        return commandRunner.execute(ctx, c -> {
            LockedContract contract = lockContractForWorker(contractId, actor.userId());
            if (!ContractStatus.CREATED.name().equals(contract.status())) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Contract cannot be accepted in status " + contract.status());
            }
            int updated = jdbc.update(
                "UPDATE contracts SET status = 'ACCEPTED' WHERE id = ? AND status = 'CREATED'",
                contractId
            );
            if (updated != 1) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Contract state changed concurrently.");
            }
            Instant recordedAt = jdbc.queryForObject("SELECT clock_timestamp()", Timestamp.class).toInstant();
            ledger.recordAudit(actor.userId(), operationId, "CONTRACT_ACCEPTED", contractId);

            return new CommandRunner.CommandResult(200, new ReceiptResponse(
                operationId, contractId, ContractStatus.ACCEPTED.name(),
                null, null, null, null, null, null, recordedAt
            ));
        });
    }

    public CommandOutcome fund(ActorPrincipal actor, UUID contractId, UUID operationId) {
        requireRole(actor, Role.CLIENT);
        rateLimiter.checkFinancialAllowed(actor.userId().toString());
        String path = "/api/v1/contracts/" + contractId + "/fund";
        String hash = RequestFingerprint.of("POST", path).sha256Hex();
        CommandContext ctx = new CommandContext(actor, operationId, hash, "POST", path);

        return commandRunner.execute(ctx, c -> {
            LockedContract contract = lockContractForClient(contractId, actor.userId());
            if (!ContractStatus.ACCEPTED.name().equals(contract.status())) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Contract must be ACCEPTED before funding.");
            }

            UUID clientWallet = ledger.findWalletAccountId(actor.userId());
            UUID escrowAccount = ledger.findEscrowAccountId(contractId);

            LedgerService.PostingResult posted = ledger.postFund(
                actor.userId(), operationId, contractId, clientWallet, escrowAccount, contract.totalMinor()
            );

            int updated = jdbc.update(
                "UPDATE contracts SET status = 'ACTIVE' WHERE id = ? AND status = 'ACCEPTED'",
                contractId
            );
            if (updated != 1) {
                throw new IllegalStateException("Expected 1 contract transitioned to ACTIVE.");
            }

            return new CommandRunner.CommandResult(200, new ReceiptResponse(
                operationId, contractId, ContractStatus.ACTIVE.name(),
                null, null, null,
                posted.transactionId(), "FUND", contract.totalMinor(), posted.createdAt()
            ));
        });
    }

    public CommandOutcome submitMilestone(ActorPrincipal actor, UUID milestoneId, UUID operationId) {
        requireRole(actor, Role.WORKER);
        rateLimiter.checkFinancialAllowed(actor.userId().toString());
        String path = "/api/v1/milestones/" + milestoneId + "/submit";
        String hash = RequestFingerprint.of("POST", path).sha256Hex();
        CommandContext ctx = new CommandContext(actor, operationId, hash, "POST", path);

        return commandRunner.execute(ctx, c -> {
            UUID contractId = lookupContractIdForMilestone(milestoneId);
            LockedContract contract = lockContractForWorker(contractId, actor.userId());
            LockedMilestone milestone = lockMilestone(milestoneId, contractId);

            if (!ContractStatus.ACTIVE.name().equals(contract.status())) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Contract must be ACTIVE before submitting work.");
            }
            if (!VerificationMode.IN_PERSON_QR.name().equals(milestone.verificationMode())) {
                throw new ApiException(
                    ApiErrorCode.STATE_CONFLICT,
                    "Use POST /api/v1/milestones/{id}/ship for SHIPPED_PARCEL milestones."
                );
            }
            if (!MilestoneStatus.PENDING.name().equals(milestone.status())) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Milestone must be PENDING to submit.");
            }

            int updated = jdbc.update(
                "UPDATE milestones SET status = 'SUBMITTED' WHERE id = ? AND status = 'PENDING'",
                milestoneId
            );
            if (updated != 1) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Milestone state changed concurrently.");
            }
            Instant recordedAt = jdbc.queryForObject("SELECT clock_timestamp()", Timestamp.class).toInstant();
            ledger.recordAudit(actor.userId(), operationId, "MILESTONE_SUBMITTED", milestoneId);

            return new CommandRunner.CommandResult(200, new ReceiptResponse(
                operationId, contractId, contract.status(),
                milestoneId, MilestoneStatus.SUBMITTED.name(),
                null, null, null, null, recordedAt
            ));
        });
    }

    public UUID lookupContractIdForMilestone(UUID milestoneId) {
        var rows = jdbc.query(
            "SELECT contract_id FROM milestones WHERE id = ?",
            (rs, i) -> UUID.fromString(rs.getString(1)),
            milestoneId
        );
        if (rows.isEmpty()) {
            throw new ApiException(ApiErrorCode.NOT_FOUND, "Milestone not found.");
        }
        return rows.get(0);
    }

    public LockedContract lockContract(UUID contractId) {
        var rows = jdbc.query(
            "SELECT id, client_id, worker_id, total_minor, status FROM contracts WHERE id = ? FOR UPDATE",
            (rs, i) -> new LockedContract(
                UUID.fromString(rs.getString("id")),
                UUID.fromString(rs.getString("client_id")),
                UUID.fromString(rs.getString("worker_id")),
                rs.getLong("total_minor"),
                rs.getString("status")
            ),
            contractId
        );
        if (rows.isEmpty()) {
            throw new ApiException(ApiErrorCode.NOT_FOUND, "Contract not found.");
        }
        return rows.get(0);
    }

    public LockedContract lockContractForClient(UUID contractId, UUID clientId) {
        LockedContract c = lockContract(contractId);
        if (!c.clientId().equals(clientId)) {
            throw new ApiException(ApiErrorCode.NOT_FOUND, "Contract not found.");
        }
        return c;
    }

    public LockedContract lockContractForWorker(UUID contractId, UUID workerId) {
        LockedContract c = lockContract(contractId);
        if (!c.workerId().equals(workerId)) {
            throw new ApiException(ApiErrorCode.NOT_FOUND, "Contract not found.");
        }
        return c;
    }

    public LockedMilestone lockMilestone(UUID milestoneId, UUID expectedContractId) {
        var rows = jdbc.query(
            """
            SELECT id, contract_id, position, amount_minor, status, verification_mode, inspection_window_seconds
            FROM milestones
            WHERE id = ? AND contract_id = ?
            FOR UPDATE
            """,
            (rs, i) -> new LockedMilestone(
                UUID.fromString(rs.getString("id")),
                UUID.fromString(rs.getString("contract_id")),
                rs.getInt("position"),
                rs.getLong("amount_minor"),
                rs.getString("status"),
                rs.getString("verification_mode"),
                rs.getObject("inspection_window_seconds", Integer.class)
            ),
            milestoneId,
            expectedContractId
        );
        if (rows.isEmpty()) {
            throw new ApiException(ApiErrorCode.NOT_FOUND, "Milestone not found.");
        }
        return rows.get(0);
    }

    public String maybeCloseContract(UUID contractId) {
        Integer openCount = jdbc.queryForObject(
            """
            SELECT COUNT(*) FROM milestones
            WHERE contract_id = ? AND status IN ('PENDING', 'SUBMITTED', 'IN_TRANSIT', 'DELIVERED_PENDING_INSPECTION', 'DISPUTED')
            """,
            Integer.class,
            contractId
        );
        if (openCount != null && openCount == 0) {
            int updated = jdbc.update(
                "UPDATE contracts SET status = 'CLOSED' WHERE id = ? AND status = 'ACTIVE'",
                contractId
            );
            if (updated != 1) {
                throw new IllegalStateException("Expected ACTIVE contract to transition to CLOSED.");
            }
            return ContractStatus.CLOSED.name();
        }
        return ContractStatus.ACTIVE.name();
    }

    private List<ContractDtos.MilestoneResponse> loadMilestones(UUID contractId) {
        return jdbc.query(
            """
            SELECT m.id, m.position, m.criteria, m.amount_minor, m.due_at, m.status,
                   m.verification_mode, m.inspection_window_seconds AS locked_inspection_window_seconds,
                   d.id AS dispute_id,
                   s.courier_name, s.tracking_number, s.dispatch_note, s.delivery_status,
                   s.dispatched_at, s.delivered_at, s.inspection_expires_at, s.inspection_window_seconds,
                   s.confirmed_at, s.release_source
            FROM milestones m
            LEFT JOIN disputes d ON d.milestone_id = m.id
            LEFT JOIN shipments s ON s.milestone_id = m.id
            WHERE m.contract_id = ?
            ORDER BY m.position ASC
            """,
            (rs, i) -> {
                ContractDtos.ShipmentSummary shipment = rs.getString("courier_name") == null
                    ? null
                    : new ContractDtos.ShipmentSummary(
                        rs.getString("courier_name"),
                        rs.getString("tracking_number"),
                        rs.getString("dispatch_note"),
                        rs.getString("delivery_status"),
                        rs.getTimestamp("dispatched_at").toInstant(),
                        rs.getTimestamp("delivered_at") == null ? null : rs.getTimestamp("delivered_at").toInstant(),
                        rs.getTimestamp("inspection_expires_at") == null ? null : rs.getTimestamp("inspection_expires_at").toInstant(),
                        rs.getInt("inspection_window_seconds"),
                        rs.getTimestamp("confirmed_at") == null ? null : rs.getTimestamp("confirmed_at").toInstant(),
                        rs.getString("release_source")
                    );
                return new ContractDtos.MilestoneResponse(
                    UUID.fromString(rs.getString("id")),
                    rs.getInt("position"),
                    rs.getString("criteria"),
                    rs.getLong("amount_minor"),
                    rs.getTimestamp("due_at").toInstant(),
                    rs.getString("status"),
                    rs.getString("verification_mode"),
                    rs.getObject("locked_inspection_window_seconds", Integer.class),
                    rs.getString("dispute_id") == null ? null : UUID.fromString(rs.getString("dispute_id")),
                    shipment
                );
            },
            contractId
        );
    }

    public static void requireRole(ActorPrincipal actor, Role expected) {
        if (actor.role() != expected) {
            throw new ApiException(ApiErrorCode.FORBIDDEN, "Operation requires role " + expected.name() + ".");
        }
    }

    public record LockedContract(UUID id, UUID clientId, UUID workerId, long totalMinor, String status) {}

    public record LockedMilestone(
        UUID id,
        UUID contractId,
        int position,
        long amountMinor,
        String status,
        String verificationMode,
        Integer inspectionWindowSeconds
    ) {}

    private record ContractRow(
        UUID id, UUID clientId, UUID workerId, String title, String status,
        long totalMinor, long escrowMinor, Instant createdAt
    ) {}
}
