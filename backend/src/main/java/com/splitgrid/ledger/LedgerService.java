package com.splitgrid.ledger;

import com.splitgrid.common.ApiErrorCode;
import com.splitgrid.common.ApiException;
import com.splitgrid.common.MoneyUtils;
import com.splitgrid.config.AppProperties;
import com.splitgrid.reliability.ChaosHook;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Exclusive posting path for FUND, RELEASE, and REFUND transfers.
 * Caller MUST already hold the parent contract, milestone, proof/dispute locks inside an active
 * ISOLATION_SERIALIZABLE transaction.
 *
 * Enforces I1-I7:
 * - Locks both distinct accounts separately in sorted UUID order.
 * - Debits with WHERE balance_minor >= :amount requiring exactly 1 returned row.
 * - Credits the exact same positive integer paise amount.
 * - Writes ledger_transactions header, 2 balanced ledger_entries, audit_log, and optional outbox_events.
 */
@Service
@Profile("!migrate & !seed")
public class LedgerService {

    public record PostingResult(UUID transactionId, Instant createdAt) {}

    private final JdbcTemplate jdbc;
    private final boolean outboxEnabled;
    private final ChaosHook chaosHook;

    public LedgerService(JdbcTemplate jdbc, AppProperties props, ChaosHook chaosHook) {
        this.jdbc = jdbc;
        this.outboxEnabled = props.outbox().enabled();
        this.chaosHook = chaosHook;
    }

    public PostingResult postFund(
        UUID actorId,
        UUID operationId,
        UUID contractId,
        UUID clientWalletAccountId,
        UUID escrowAccountId,
        long amountMinor
    ) {
        return postTransfer(
            actorId, operationId, "FUND", contractId, null,
            clientWalletAccountId, escrowAccountId, amountMinor, false
        );
    }

    public PostingResult postRelease(
        UUID actorId,
        UUID operationId,
        UUID milestoneId,
        int milestonePosition,
        UUID escrowAccountId,
        UUID workerWalletAccountId,
        long amountMinor
    ) {
        return postRelease(
            actorId, operationId, milestoneId, escrowAccountId, workerWalletAccountId,
            amountMinor, milestonePosition == 2
        );
    }

    public PostingResult postRelease(
        UUID actorId,
        UUID operationId,
        UUID milestoneId,
        UUID escrowAccountId,
        UUID workerWalletAccountId,
        long amountMinor,
        boolean allowM2ChaosBarrier
    ) {
        return postTransfer(
            actorId, operationId, "RELEASE", null, milestoneId,
            escrowAccountId, workerWalletAccountId, amountMinor, allowM2ChaosBarrier
        );
    }

    public PostingResult postRefund(
        UUID actorId,
        UUID operationId,
        UUID milestoneId,
        UUID escrowAccountId,
        UUID clientWalletAccountId,
        long amountMinor
    ) {
        return postTransfer(
            actorId, operationId, "REFUND", null, milestoneId,
            escrowAccountId, clientWalletAccountId, amountMinor, false
        );
    }

    public UUID findWalletAccountId(UUID ownerId) {
        var rows = jdbc.query(
            "SELECT id FROM accounts WHERE owner_id = ? AND kind = 'WALLET'",
            (rs, i) -> UUID.fromString(rs.getString(1)),
            ownerId
        );
        if (rows.isEmpty()) {
            throw new ApiException(ApiErrorCode.INTERNAL_ERROR, "Expected wallet account missing.");
        }
        return rows.get(0);
    }

    public UUID findEscrowAccountId(UUID contractId) {
        var rows = jdbc.query(
            "SELECT id FROM accounts WHERE contract_id = ? AND kind = 'ESCROW'",
            (rs, i) -> UUID.fromString(rs.getString(1)),
            contractId
        );
        if (rows.isEmpty()) {
            throw new ApiException(ApiErrorCode.INTERNAL_ERROR, "Expected escrow account missing.");
        }
        return rows.get(0);
    }

    public void recordAudit(UUID actorId, UUID operationId, String action, UUID resourceId) {
        int inserted = jdbc.update(
            """
            INSERT INTO audit_logs (id, actor_id, operation_id, action, resource_id, occurred_at)
            VALUES (?, ?, ?, ?, ?, clock_timestamp())
            """,
            UUID.randomUUID(),
            actorId,
            operationId,
            action,
            resourceId
        );
        if (inserted != 1) {
            throw new IllegalStateException("Expected 1 audit row inserted.");
        }
    }

    private PostingResult postTransfer(
        UUID actorId,
        UUID operationId,
        String kind,
        UUID fundingContractId,
        UUID milestoneId,
        UUID debitAccountId,
        UUID creditAccountId,
        long amountMinor,
        boolean allowM2ChaosBarrier
    ) {
        MoneyUtils.requireValidAmount(amountMinor, "amountMinor");
        if (debitAccountId.equals(creditAccountId)) {
            throw new IllegalStateException("Debit and credit accounts must be distinct.");
        }

        // Lock both accounts separately in deterministic sorted UUID order (ARCHITECTURE.md step 4).
        UUID first = debitAccountId.compareTo(creditAccountId) <= 0 ? debitAccountId : creditAccountId;
        UUID second = first.equals(debitAccountId) ? creditAccountId : debitAccountId;
        lockAccount(first);
        lockAccount(second);

        // Guarded debit: require balance_minor >= amountMinor and exactly 1 updated row.
        var debited = jdbc.query(
            """
            UPDATE accounts
            SET balance_minor = balance_minor - ?
            WHERE id = ? AND balance_minor >= ?
            RETURNING balance_minor
            """,
            (rs, i) -> rs.getLong(1),
            amountMinor,
            debitAccountId,
            amountMinor
        );
        if (debited.size() != 1) {
            if ("FUND".equals(kind)) {
                throw new ApiException(ApiErrorCode.INSUFFICIENT_FUNDS, "Insufficient wallet balance to fund escrow.", operationId);
            }
            throw new IllegalStateException("Escrow debit failed balance guard for transfer kind " + kind);
        }

        int credited = jdbc.update(
            "UPDATE accounts SET balance_minor = balance_minor + ? WHERE id = ?",
            amountMinor,
            creditAccountId
        );
        if (credited != 1) {
            throw new IllegalStateException("Expected 1 credit account updated, got " + credited);
        }

        UUID transactionId = UUID.randomUUID();
        Timestamp nowTs = jdbc.queryForObject(
            """
            INSERT INTO ledger_transactions
              (id, actor_id, operation_id, kind, funding_contract_id, milestone_id, amount_minor, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, clock_timestamp())
            RETURNING created_at
            """,
            Timestamp.class,
            transactionId,
            actorId,
            operationId,
            kind,
            fundingContractId,
            milestoneId,
            amountMinor
        );
        if (nowTs == null) {
            throw new IllegalStateException("Failed to insert ledger_transactions row.");
        }

        // Debit entry (-amountMinor) and credit entry (+amountMinor)
        int debitEntry = jdbc.update(
            "INSERT INTO ledger_entries (transaction_id, account_id, delta_minor) VALUES (?, ?, ?)",
            transactionId,
            debitAccountId,
            -amountMinor
        );
        int creditEntry = jdbc.update(
            "INSERT INTO ledger_entries (transaction_id, account_id, delta_minor) VALUES (?, ?, ?)",
            transactionId,
            creditAccountId,
            amountMinor
        );
        if (debitEntry != 1 || creditEntry != 1) {
            throw new IllegalStateException("Expected exactly 2 ledger entries inserted.");
        }

        // T10 one-shot lab barrier AFTER first posting write and BEFORE commit (disabled by default).
        if (allowM2ChaosBarrier && chaosHook != null) {
            chaosHook.onM2BeforeCommit(jdbc, operationId);
        }

        if (outboxEnabled) {
            int outbox = jdbc.update(
                """
                INSERT INTO outbox_events (event_id, attempts, next_try_at)
                VALUES (?, 0, clock_timestamp())
                """,
                transactionId
            );
            if (outbox != 1) {
                throw new IllegalStateException("Expected 1 outbox event inserted.");
            }
        }

        UUID auditResource = fundingContractId != null ? fundingContractId : milestoneId;
        recordAudit(actorId, operationId, "LEDGER_" + kind, auditResource);

        return new PostingResult(transactionId, nowTs.toInstant());
    }

    private void lockAccount(UUID accountId) {
        var rows = jdbc.query(
            "SELECT id FROM accounts WHERE id = ? FOR UPDATE",
            (rs, i) -> rs.getString(1),
            accountId
        );
        if (rows.size() != 1) {
            throw new IllegalStateException("Expected account row to lock: " + accountId);
        }
    }
}
