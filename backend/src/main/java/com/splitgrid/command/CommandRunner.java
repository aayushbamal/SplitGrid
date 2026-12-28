package com.splitgrid.command;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.splitgrid.common.ApiErrorCode;
import com.splitgrid.common.ApiException;
import com.splitgrid.common.ReceiptResponse;
import com.splitgrid.config.AppProperties;
import com.splitgrid.reliability.ChaosHook;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Outer non-transactional command runner executing one fresh ISOLATION_SERIALIZABLE
 * transaction per attempt, matching ARCHITECTURE.md exactly.
 *
 * Guarantees:
 * - Catch & jitter backoff happen OUTSIDE the transaction so commit exceptions are visible.
 * - Claims (actor_id, operation_id) first via ON CONFLICT DO NOTHING RETURNING operation_id.
 * - Compares request_hash BEFORE any business state or token expiry check.
 * - Any validation error rolls back the provisional claim completely.
 * - Bounded 4 total attempts and 8-second total deadline.
 */
@Component
@Profile("!migrate & !seed")
public class CommandRunner {

    private static final Logger log = LoggerFactory.getLogger(CommandRunner.class);

    @FunctionalInterface
    public interface Sleeper {
        void sleepMillis(long millis) throws InterruptedException;
    }

    public record CommandResult(int httpStatus, ReceiptResponse receipt) {}

    @FunctionalInterface
    public interface CommandAction {
        CommandResult execute(CommandContext ctx);
    }

    private final JdbcTemplate jdbc;
    private final PlatformTransactionManager txManager;
    private final ObjectMapper objectMapper;
    private final CommandMetrics metrics;
    private final ChaosHook chaosHook;
    private final int maxAttempts;
    private final long budgetNanos;
    private final List<Long> backoffCapsMillis;
    private final LongSupplier nanoTime;
    private final Sleeper sleeper;

    @Autowired
    public CommandRunner(
        JdbcTemplate jdbc,
        PlatformTransactionManager txManager,
        ObjectMapper objectMapper,
        CommandMetrics metrics,
        ChaosHook chaosHook,
        AppProperties props
    ) {
        this(
            jdbc,
            txManager,
            objectMapper,
            metrics,
            chaosHook,
            props.command().maxAttempts(),
            props.command().budgetMillis(),
            props.command().backoffCapsMillis(),
            System::nanoTime,
            Thread::sleep
        );
    }

    public CommandRunner(
        JdbcTemplate jdbc,
        PlatformTransactionManager txManager,
        ObjectMapper objectMapper,
        CommandMetrics metrics,
        ChaosHook chaosHook,
        int maxAttempts,
        long budgetMillis,
        List<Long> backoffCapsMillis,
        LongSupplier nanoTime,
        Sleeper sleeper
    ) {
        this.jdbc = jdbc;
        this.txManager = txManager;
        this.objectMapper = objectMapper;
        this.metrics = metrics;
        this.chaosHook = chaosHook;
        this.maxAttempts = maxAttempts;
        this.budgetNanos = budgetMillis * 1_000_000L;
        this.backoffCapsMillis = backoffCapsMillis;
        this.nanoTime = nanoTime;
        this.sleeper = sleeper;
    }

    public CommandOutcome execute(CommandContext ctx, CommandAction action) {
        long startNanos = nanoTime.getAsLong();
        long deadlineNanos = startNanos + budgetNanos;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            long remainingMs = (deadlineNanos - nanoTime.getAsLong()) / 1_000_000L;
            if (remainingMs <= 0L) {
                metrics.recordUnknownOutcome();
                throw new ApiException(
                    ApiErrorCode.UNKNOWN_OUTCOME,
                    "Request budget expired. Check operation status before retrying.",
                    ctx.operationId()
                );
            }

            int timeoutSec = (int) Math.max(1L, Math.min(8L, (remainingMs + 999L) / 1000L));
            TransactionTemplate txTemplate = new TransactionTemplate(txManager);
            txTemplate.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
            txTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
            txTemplate.setTimeout(timeoutSec);

            AtomicBoolean writeStarted = new AtomicBoolean(false);
            try {
                CommandOutcome outcome = txTemplate.execute(status -> {
                    // Step 1: Claim actor + operation key inside serializable tx.
                    List<UUID> claimed = jdbc.query(
                        """
                        INSERT INTO idempotency_keys (actor_id, operation_id, request_hash)
                        VALUES (?, ?, ?)
                        ON CONFLICT (actor_id, operation_id) DO NOTHING
                        RETURNING operation_id
                        """,
                        (rs, i) -> UUID.fromString(rs.getString(1)),
                        ctx.actor().userId(),
                        ctx.operationId(),
                        ctx.requestHash()
                    );

                    if (claimed.isEmpty()) {
                        // Loser reads committed record and verifies fingerprint BEFORE state/expiry checks.
                        return readAndReplayExisting(ctx);
                    }

                    writeStarted.set(true);
                    CommandResult result = action.execute(ctx);
                    String serialized = serializeReceipt(result.receipt());
                    int updated = jdbc.update(
                        """
                        UPDATE idempotency_keys
                        SET http_status = ?, response_body = CAST(? AS jsonb)
                        WHERE actor_id = ? AND operation_id = ?
                        """,
                        result.httpStatus(),
                        serialized,
                        ctx.actor().userId(),
                        ctx.operationId()
                    );
                    if (updated != 1) {
                        throw new IllegalStateException("Expected 1 idempotency key row updated, got " + updated);
                    }
                    return new CommandOutcome(result.httpStatus(), result.receipt(), false);
                });

                if (outcome == null) {
                    throw new IllegalStateException("Transaction template returned null outcome.");
                }

                // T06 post-commit response-loss simulation hook (lab-only, disabled by default).
                if (!outcome.replayed() && chaosHook != null) {
                    chaosHook.afterCommitBeforeResponse(ctx.operationId(), () -> metrics.recordUnknownOutcome());
                }

                metrics.recordDurationNanos(nanoTime.getAsLong() - startNanos);
                return outcome;
            } catch (ApiException ex) {
                throw ex;
            } catch (RetryClaimException ex) {
                handleRetry(ctx, attempt, deadlineNanos, "CLAIM_INVISIBLE", null, ex);
            } catch (RuntimeException ex) {
                SqlErrorClassifier.Classification cls = SqlErrorClassifier.classify(ex, writeStarted.get());
                log.warn(
                    "command_attempt_failed op={} attempt={} kind={} sqlState={} constraint={}",
                    ctx.operationId(), attempt, cls.kind(), cls.sqlState(), cls.constraintName()
                );

                switch (cls.kind()) {
                    case UNIQUE_VIOLATION -> handleUniqueViolation(ctx, attempt, deadlineNanos, cls.constraintName(), ex);
                    case RETRYABLE_ABORT -> handleRetry(ctx, attempt, deadlineNanos, cls.sqlState(), ApiErrorCode.RETRY_LATER, ex);
                    case UNCERTAIN_COMMIT -> {
                        metrics.recordUnknownOutcome();
                        Optional<CommandOutcome> recovered = tryRecoverCommitted(ctx);
                        if (recovered.isPresent()) {
                            metrics.recordDurationNanos(nanoTime.getAsLong() - startNanos);
                            return recovered.get();
                        }
                        if (attempt < maxAttempts && nanoTime.getAsLong() < deadlineNanos) {
                            handleRetry(ctx, attempt, deadlineNanos, cls.sqlState(), ApiErrorCode.UNKNOWN_OUTCOME, ex);
                        } else {
                            throw new ApiException(
                                ApiErrorCode.UNKNOWN_OUTCOME,
                                "Check payment status before retrying.",
                                ctx.operationId(),
                                null,
                                ex
                            );
                        }
                    }
                    case UNAVAILABLE -> handleRetry(ctx, attempt, deadlineNanos, cls.sqlState(), ApiErrorCode.RETRY_LATER, ex);
                    case NON_RETRYABLE -> throw ex;
                }
            }
        }

        throw new ApiException(
            ApiErrorCode.RETRY_LATER,
            "Operation could not complete within retry budget. Check status before retrying.",
            ctx.operationId()
        );
    }

    private CommandOutcome readAndReplayExisting(CommandContext ctx) {
        var rows = jdbc.query(
            """
            SELECT request_hash, http_status, response_body::text AS body_text
            FROM idempotency_keys
            WHERE actor_id = ? AND operation_id = ?
            """,
            (rs, i) -> new ExistingKey(
                rs.getString("request_hash"),
                rs.getObject("http_status", Integer.class),
                rs.getString("body_text")
            ),
            ctx.actor().userId(),
            ctx.operationId()
        );

        if (rows.isEmpty() || rows.get(0).httpStatus() == null || rows.get(0).bodyText() == null) {
            throw new RetryClaimException();
        }
        ExistingKey existing = rows.get(0);
        if (!existing.requestHash().equals(ctx.requestHash())) {
            throw new ApiException(
                ApiErrorCode.KEY_REUSED,
                "Idempotency-Key was already used for a different request.",
                ctx.operationId()
            );
        }
        ReceiptResponse saved = deserializeReceipt(existing.bodyText());
        metrics.recordReplay();
        return new CommandOutcome(existing.httpStatus(), saved, true);
    }

    private Optional<CommandOutcome> tryRecoverCommitted(CommandContext ctx) {
        try {
            TransactionTemplate readTx = new TransactionTemplate(txManager);
            readTx.setReadOnly(true);
            readTx.setTimeout(2);
            return readTx.execute(status -> {
                var rows = jdbc.query(
                    """
                    SELECT request_hash, http_status, response_body::text AS body_text
                    FROM idempotency_keys
                    WHERE actor_id = ? AND operation_id = ?
                    """,
                    (rs, i) -> new ExistingKey(
                        rs.getString("request_hash"),
                        rs.getObject("http_status", Integer.class),
                        rs.getString("body_text")
                    ),
                    ctx.actor().userId(),
                    ctx.operationId()
                );
                if (rows.isEmpty() || rows.get(0).httpStatus() == null || rows.get(0).bodyText() == null) {
                    return Optional.empty();
                }
                ExistingKey existing = rows.get(0);
                if (!existing.requestHash().equals(ctx.requestHash())) {
                    throw new ApiException(
                        ApiErrorCode.KEY_REUSED,
                        "Idempotency-Key was already used for a different request.",
                        ctx.operationId()
                    );
                }
                metrics.recordReplay();
                return Optional.of(new CommandOutcome(
                    existing.httpStatus(),
                    deserializeReceipt(existing.bodyText()),
                    true
                ));
            });
        } catch (ApiException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("recovery_lookup_failed op={} type={}", ctx.operationId(), ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private void handleUniqueViolation(
        CommandContext ctx,
        int attempt,
        long deadlineNanos,
        String constraint,
        RuntimeException ex
    ) {
        String c = constraint == null ? "" : constraint;
        if (c.contains("idempotency_keys") || c.contains("uq_operation")) {
            handleRetry(ctx, attempt, deadlineNanos, "23505:" + c, ApiErrorCode.RETRY_LATER, ex);
            return;
        }
        if (c.contains("uq_funding") || c.contains("uq_settlement") || c.contains("disputes_milestone_id")
            || c.contains("shipments_last_event_id")) {
            throw new ApiException(
                ApiErrorCode.STATE_CONFLICT,
                "Operation conflicts with an already completed funding, settlement, shipment event, or dispute.",
                ctx.operationId(),
                null,
                ex
            );
        }
        if (c.contains("delivery_proofs")) {
            throw new ApiException(ApiErrorCode.PROOF_INVALID, "Proof conflict.", ctx.operationId(), null, ex);
        }
        throw new ApiException(ApiErrorCode.INTERNAL_ERROR, "Unexpected constraint violation.", ctx.operationId(), null, ex);
    }

    private void handleRetry(
        CommandContext ctx,
        int attempt,
        long deadlineNanos,
        String reason,
        ApiErrorCode exhaustedCode,
        RuntimeException cause
    ) {
        ApiErrorCode code = exhaustedCode == null ? ApiErrorCode.RETRY_LATER : exhaustedCode;
        if (attempt >= maxAttempts) {
            throw new ApiException(
                code,
                code == ApiErrorCode.UNKNOWN_OUTCOME
                    ? "Check payment status before retrying."
                    : "Temporary database conflict. Check pending status before retrying.",
                ctx.operationId(),
                null,
                cause
            );
        }
        long cap = backoffCapsMillis.isEmpty()
            ? 50L
            : backoffCapsMillis.get(Math.min(attempt - 1, backoffCapsMillis.size() - 1));
        long delayMs = cap <= 0L ? 0L : ThreadLocalRandom.current().nextLong(0L, cap + 1L);
        long remainingMs = (deadlineNanos - nanoTime.getAsLong()) / 1_000_000L;
        if (remainingMs <= delayMs) {
            throw new ApiException(
                ApiErrorCode.UNKNOWN_OUTCOME,
                "Request budget expired during retry. Check operation status before retrying.",
                ctx.operationId(),
                null,
                cause
            );
        }
        metrics.recordRetry();
        log.info("command_retry op={} attempt={} nextAttempt={} delayMs={} reason={}",
            ctx.operationId(), attempt, attempt + 1, delayMs, reason);
        try {
            if (delayMs > 0L) {
                sleeper.sleepMillis(delayMs);
            }
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new ApiException(
                ApiErrorCode.UNKNOWN_OUTCOME,
                "Interrupted while retrying. Check operation status.",
                ctx.operationId(),
                null,
                ie
            );
        }
    }

    private String serializeReceipt(ReceiptResponse receipt) {
        try {
            return objectMapper.writeValueAsString(receipt);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize receipt.", ex);
        }
    }

    private ReceiptResponse deserializeReceipt(String json) {
        try {
            return objectMapper.readValue(json, ReceiptResponse.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to deserialize stored receipt.", ex);
        }
    }

    private record ExistingKey(String requestHash, Integer httpStatus, String bodyText) {}

    private static final class RetryClaimException extends RuntimeException {}
}
