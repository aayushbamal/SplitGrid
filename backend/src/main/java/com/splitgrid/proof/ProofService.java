package com.splitgrid.proof;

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
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("!migrate & !seed")
public class ProofService {

    private final JdbcTemplate jdbc;
    private final ContractService contractService;
    private final CommandRunner commandRunner;
    private final LedgerService ledger;
    private final ProofTokenService tokenService;
    private final RateLimiterService rateLimiter;
    private final long ttlSeconds;

    public ProofService(
        JdbcTemplate jdbc,
        ContractService contractService,
        CommandRunner commandRunner,
        LedgerService ledger,
        ProofTokenService tokenService,
        RateLimiterService rateLimiter,
        AppProperties props
    ) {
        this.jdbc = jdbc;
        this.contractService = contractService;
        this.commandRunner = commandRunner;
        this.ledger = ledger;
        this.tokenService = tokenService;
        this.rateLimiter = rateLimiter;
        this.ttlSeconds = props.proof().ttlSeconds();
    }

    /**
     * Separate rotation command with NO stored plaintext receipt (ARCHITECTURE.md step 7).
     * Never logged or stored raw. Replaces any previous outstanding proof digest and expiry.
     */
    @Transactional(isolation = Isolation.SERIALIZABLE)
    public ProofDtos.ProofResponse issueQr(ActorPrincipal actor, UUID milestoneId) {
        ContractService.requireRole(actor, Role.WORKER);
        rateLimiter.checkProofAllowed(actor.userId().toString());

        UUID contractId = contractService.lookupContractIdForMilestone(milestoneId);
        ContractService.LockedContract contract = contractService.lockContractForWorker(contractId, actor.userId());
        ContractService.LockedMilestone milestone = contractService.lockMilestone(milestoneId, contractId);

        if (!ContractStatus.ACTIVE.name().equals(contract.status())) {
            throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Contract must be ACTIVE to issue delivery proof.");
        }
        if (!VerificationMode.IN_PERSON_QR.name().equals(milestone.verificationMode())) {
            throw new ApiException(ApiErrorCode.STATE_CONFLICT, "QR proof is only supported for IN_PERSON_QR milestones.");
        }
        if (!MilestoneStatus.SUBMITTED.name().equals(milestone.status())) {
            throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Milestone must be SUBMITTED to issue delivery proof.");
        }

        String rawToken = tokenService.generateToken();
        String digest = tokenService.digest(rawToken);

        // Evaluate DB clock_timestamp() for expiry. Replace unconsumed previous proof on rotation.
        var rows = jdbc.query(
            """
            INSERT INTO delivery_proofs (milestone_id, token_digest, issued_by, expires_at, consumed_at, revoked_at)
            VALUES (?, ?, ?, clock_timestamp() + make_interval(secs => ?), NULL, NULL)
            ON CONFLICT (milestone_id) DO UPDATE
              SET token_digest = EXCLUDED.token_digest,
                  issued_by = EXCLUDED.issued_by,
                  expires_at = EXCLUDED.expires_at,
                  revoked_at = NULL
            WHERE delivery_proofs.consumed_at IS NULL
            RETURNING expires_at
            """,
            (rs, i) -> rs.getTimestamp("expires_at").toInstant(),
            milestoneId,
            digest,
            actor.userId(),
            (double) ttlSeconds
        );
        if (rows.size() != 1) {
            throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Proof has already been consumed.");
        }

        ledger.recordAudit(actor.userId(), null, "PROOF_ISSUED", milestoneId);
        return new ProofDtos.ProofResponse(milestoneId, rawToken, rows.get(0));
    }

    /**
     * Atomic verification and payment release inside one ISOLATION_SERIALIZABLE transaction.
     * - Fingerprints token SHA-256 digest (never raw token).
     * - Checks SUBMITTED state BEFORE validating proof (409 vs 422 distinction per API_SPECIFICATION.md).
     * - Evaluates clock_timestamp() ONCE for expiry check and consumed_at write.
     */
    public CommandOutcome verifyAndRelease(
        ActorPrincipal actor,
        UUID milestoneId,
        UUID operationId,
        ProofDtos.VerifyMilestoneRequest req
    ) {
        ContractService.requireRole(actor, Role.CLIENT);
        rateLimiter.checkFinancialAllowed(actor.userId().toString());
        rateLimiter.checkProofAllowed(actor.userId().toString());

        if (!Boolean.TRUE.equals(req.confirmed())) {
            throw new ApiException(ApiErrorCode.INVALID_INPUT, "Explicit confirmed=true is required to release payment.");
        }

        // Fingerprint uses token digest in place of raw text (ARCHITECTURE.md step 2).
        String tokenDigest = tokenService.digest(req.token());
        String path = "/api/v1/milestones/" + milestoneId + "/verify";
        String hash = RequestFingerprint.of("POST", path)
            .field("tokenDigest", tokenDigest)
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
            if (!VerificationMode.IN_PERSON_QR.name().equals(milestone.verificationMode())) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Use confirm-delivery for SHIPPED_PARCEL milestones.");
            }
            // Check SUBMITTED state BEFORE validating proof token (API_SPECIFICATION.md rule).
            if (!MilestoneStatus.SUBMITTED.name().equals(milestone.status())) {
                throw new ApiException(
                    ApiErrorCode.STATE_CONFLICT,
                    "Milestone is not in SUBMITTED state (current: " + milestone.status() + ")."
                );
            }

            if (!tokenService.isValidFormat(req.token())) {
                throw new ApiException(ApiErrorCode.PROOF_INVALID, "Delivery proof is invalid.");
            }

            // Lock proof row in canonical order (contract -> milestone -> proof -> accounts).
            jdbc.query(
                "SELECT milestone_id FROM delivery_proofs WHERE milestone_id = ? FOR UPDATE",
                (rs, i) -> rs.getString(1),
                milestoneId
            );

            // Atomically consume matching live proof using a single clock_timestamp() instant.
            var consumed = jdbc.query(
                """
                WITH ts AS (SELECT clock_timestamp() AS t)
                UPDATE delivery_proofs p
                SET consumed_at = ts.t
                FROM ts
                WHERE p.milestone_id = ?
                  AND p.token_digest = ?
                  AND p.consumed_at IS NULL
                  AND p.revoked_at IS NULL
                  AND p.expires_at > ts.t
                RETURNING p.consumed_at
                """,
                (rs, i) -> rs.getTimestamp("consumed_at").toInstant(),
                milestoneId,
                tokenDigest
            );
            if (consumed.size() != 1) {
                throw new ApiException(ApiErrorCode.PROOF_INVALID, "Delivery proof is invalid, expired, or rotated.");
            }

            int msUpdated = jdbc.update(
                "UPDATE milestones SET status = 'RELEASED' WHERE id = ? AND status = 'SUBMITTED'",
                milestoneId
            );
            if (msUpdated != 1) {
                throw new ApiException(ApiErrorCode.STATE_CONFLICT, "Milestone state changed concurrently.");
            }

            UUID escrowAccount = ledger.findEscrowAccountId(contractId);
            UUID workerWallet = ledger.findWalletAccountId(contract.workerId());
            LedgerService.PostingResult posted = ledger.postRelease(
                actor.userId(), operationId, milestoneId, milestone.position(),
                escrowAccount, workerWallet, milestone.amountMinor()
            );

            String newContractStatus = contractService.maybeCloseContract(contractId);
            Instant recordedAt = posted.createdAt();

            return new CommandRunner.CommandResult(200, new ReceiptResponse(
                operationId, contractId, newContractStatus,
                milestoneId, MilestoneStatus.RELEASED.name(),
                null,
                posted.transactionId(), "RELEASE", milestone.amountMinor(), recordedAt
            ));
        });
    }
}
