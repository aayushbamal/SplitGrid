package com.splitgrid.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.splitgrid.auth.ActorPrincipal;
import com.splitgrid.auth.Role;
import com.splitgrid.common.ApiErrorCode;
import com.splitgrid.common.ApiException;
import com.splitgrid.common.ReceiptResponse;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

class CommandRunnerTest {

    private JdbcTemplate jdbc;
    private PlatformTransactionManager txManager;
    private ObjectMapper mapper;
    private CommandMetrics metrics;
    private List<Long> recordedSleeps;
    private CommandRunner runner;
    private CommandContext ctx;

    @BeforeEach
    void setup() {
        jdbc = mock(JdbcTemplate.class);
        txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any(TransactionDefinition.class)))
            .thenAnswer(inv -> new SimpleTransactionStatus());
        mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        metrics = new CommandMetrics(new SimpleMeterRegistry());
        recordedSleeps = new ArrayList<>();
        runner = new CommandRunner(
            jdbc, txManager, mapper, metrics, null,
            4, 8000L, List.of(50L, 100L, 200L),
            System::nanoTime,
            recordedSleeps::add
        );
        ActorPrincipal actor = new ActorPrincipal(UUID.randomUUID(), "client@example.test", Role.CLIENT, true);
        ctx = new CommandContext(actor, UUID.randomUUID(), "abc123", "POST", "/api/v1/contracts/1/fund");
    }

    @Test
    void retriesUpToFourTotalAttemptsOn40001AndThenReturns503() {
        AtomicInteger attempts = new AtomicInteger();
        when(jdbc.query(anyString(), any(RowMapper.class), any(), any(), any()))
            .thenAnswer(inv -> {
                attempts.incrementAndGet();
                throw new RuntimeException(new SQLException("serialize", "40001"));
            });

        assertThatThrownBy(() -> runner.execute(ctx, c -> null))
            .isInstanceOf(ApiException.class)
            .satisfies(ex -> {
                ApiException api = (ApiException) ex;
                assertThat(api.code()).isEqualTo(ApiErrorCode.RETRY_LATER);
                assertThat(api.operationId()).isEqualTo(ctx.operationId());
            });

        assertThat(attempts.get()).isEqualTo(4);
        assertThat(metrics.retries()).isEqualTo(3);
        assertThat(recordedSleeps).hasSize(3);
        assertThat(recordedSleeps.get(0)).isBetween(0L, 50L);
        assertThat(recordedSleeps.get(1)).isBetween(0L, 100L);
        assertThat(recordedSleeps.get(2)).isBetween(0L, 200L);
    }

    @Test
    void succeedsOnThirdAttemptAfter40P01Deadlock() {
        AtomicInteger attempts = new AtomicInteger();
        ReceiptResponse receipt = new ReceiptResponse(
            ctx.operationId(), UUID.randomUUID(), "ACTIVE", null, null, null,
            UUID.randomUUID(), "FUND", 1_000_000L, Instant.parse("2030-01-01T00:00:00Z")
        );
        when(jdbc.query(anyString(), any(RowMapper.class), any(), any(), any()))
            .thenAnswer(inv -> {
                if (attempts.incrementAndGet() < 3) {
                    throw new RuntimeException(new SQLException("deadlock", "40P01"));
                }
                return List.of(ctx.operationId());
            });
        when(jdbc.update(anyString(), any(), any(), any(), any())).thenReturn(1);

        CommandOutcome outcome = runner.execute(ctx, c -> new CommandRunner.CommandResult(200, receipt));
        assertThat(outcome.httpStatus()).isEqualTo(200);
        assertThat(outcome.replayed()).isFalse();
        assertThat(attempts.get()).isEqualTo(3);
        assertThat(metrics.retries()).isEqualTo(2);
    }

    @Test
    void doesNotRetryBusinessError() {
        when(jdbc.query(anyString(), any(RowMapper.class), any(), any(), any()))
            .thenReturn(List.of(ctx.operationId()));

        assertThatThrownBy(() -> runner.execute(ctx, c -> {
            throw new ApiException(ApiErrorCode.PROOF_INVALID, "invalid proof");
        }))
            .isInstanceOf(ApiException.class)
            .extracting(e -> ((ApiException) e).code())
            .isEqualTo(ApiErrorCode.PROOF_INVALID);

        assertThat(metrics.retries()).isZero();
        assertThat(recordedSleeps).isEmpty();
    }

    @Test
    void mapsDuplicateSettlementUniqueViolationToStateConflict() {
        when(jdbc.query(anyString(), any(RowMapper.class), any(), any(), any()))
            .thenReturn(List.of(ctx.operationId()));

        assertThatThrownBy(() -> runner.execute(ctx, c -> {
            throw new RuntimeException(new SQLException(
                "duplicate key value violates unique constraint \"uq_settlement\"", "23505"
            ));
        }))
            .isInstanceOf(ApiException.class)
            .extracting(e -> ((ApiException) e).code())
            .isEqualTo(ApiErrorCode.STATE_CONFLICT);
    }

    @Test
    void doesNotSleepWhenTransactionSucceedsFirstTry() {
        ReceiptResponse receipt = new ReceiptResponse(
            ctx.operationId(), UUID.randomUUID(), "CREATED", null, null, null,
            null, null, null, Instant.parse("2030-01-01T00:00:00Z")
        );
        when(jdbc.query(anyString(), any(RowMapper.class), any(), any(), any()))
            .thenReturn(List.of(ctx.operationId()));
        when(jdbc.update(anyString(), any(), any(), any(), any())).thenReturn(1);

        CommandOutcome out = runner.execute(ctx, c -> new CommandRunner.CommandResult(201, receipt));
        assertThat(out.httpStatus()).isEqualTo(201);
        assertThat(recordedSleeps).isEmpty();
    }
}
