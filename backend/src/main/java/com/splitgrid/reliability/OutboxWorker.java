package com.splitgrid.reliability;

import com.splitgrid.config.AppProperties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Optional transactional outbox worker (P1, T15).
 * Safely delivers events to local delivered_events table with idempotent PK handling.
 * Never re-executes any financial command.
 */
@Service
@Profile("!migrate & !seed")
@ConditionalOnProperty(name = "app.outbox.enabled", havingValue = "true")
public class OutboxWorker {

    private static final Logger log = LoggerFactory.getLogger(OutboxWorker.class);
    private static final int MAX_ATTEMPTS_BEFORE_FLAG = 5;

    private final JdbcTemplate jdbc;
    private final PlatformTransactionManager txManager;
    private final long maxBackoffSeconds;

    public OutboxWorker(JdbcTemplate jdbc, PlatformTransactionManager txManager, AppProperties props) {
        this.jdbc = jdbc;
        this.txManager = txManager;
        this.maxBackoffSeconds = Math.max(5L, props.outbox().maxBackoffSeconds());
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-delay-millis:2000}", initialDelay = 3000)
    public void pollAndDeliver() {
        processOneDueEvent();
    }

    public boolean processOneDueEvent() {
        AtomicReference<DueEvent> picked = new AtomicReference<>();

        try {
            TransactionTemplate tx = new TransactionTemplate(txManager);
            tx.setTimeout(3);
            DueEvent due = tx.execute(status -> {
                var rows = jdbc.query(
                    """
                    SELECT event_id, attempts
                    FROM outbox_events
                    WHERE delivered_at IS NULL AND next_try_at <= clock_timestamp()
                    ORDER BY next_try_at ASC
                    LIMIT 1
                    FOR UPDATE SKIP LOCKED
                    """,
                    (rs, i) -> new DueEvent(UUID.fromString(rs.getString("event_id")), rs.getInt("attempts"))
                );
                if (rows.isEmpty()) {
                    return null;
                }
                DueEvent e = rows.get(0);
                picked.set(e);
                // Idempotent local notification insert (duplicate delivery attempts are harmless).
                jdbc.update(
                    """
                    INSERT INTO delivered_events (event_id, delivered_at)
                    VALUES (?, clock_timestamp())
                    ON CONFLICT (event_id) DO NOTHING
                    """,
                    e.eventId()
                );
                jdbc.update(
                    """
                    UPDATE outbox_events
                    SET delivered_at = clock_timestamp(), attempts = attempts + 1
                    WHERE event_id = ? AND delivered_at IS NULL
                    """,
                    e.eventId()
                );
                return e;
            });
            if (due != null) {
                log.info("outbox_delivered eventId={}", due.eventId());
                return true;
            }
            return false;
        } catch (Exception ex) {
            log.warn("outbox_delivery_failed type={}", ex.getClass().getSimpleName());
            DueEvent failed = picked.get();
            if (failed != null) {
                recordFailureIfPending(failed.eventId(), failed.attempts());
            }
            return false;
        }
    }

    private void recordFailureIfPending(UUID eventId, int priorAttempts) {
        if (eventId == null) {
            return;
        }
        int nextAttempts = priorAttempts + 1;
        long backoffSec = Math.min(maxBackoffSeconds, 1L << Math.min(nextAttempts, 6));
        try {
            jdbc.update(
                """
                UPDATE outbox_events
                SET attempts = ?, next_try_at = clock_timestamp() + make_interval(secs => ?)
                WHERE event_id = ? AND delivered_at IS NULL
                """,
                nextAttempts,
                (double) backoffSec,
                eventId
            );
            if (nextAttempts >= MAX_ATTEMPTS_BEFORE_FLAG) {
                log.error("outbox_event_flagged eventId={} attempts={}", eventId, nextAttempts);
            }
        } catch (Exception ignored) {
            // Next scheduler tick retries safely.
        }
    }

    private record DueEvent(UUID eventId, int attempts) {}
}
