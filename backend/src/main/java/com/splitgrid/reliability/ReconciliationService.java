package com.splitgrid.reliability;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.splitgrid.command.CommandMetrics;
import com.splitgrid.common.ApiErrorCode;
import com.splitgrid.common.ApiException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Independent reconciliation engine executing Q1-Q6 from DATABASE_SCHEMA.md verbatim
 * inside a single consistent REPEATABLE_READ read-only snapshot, then persisting the
 * timestamped result into reconciliation_runs. Never alters balances or ledger rows.
 */
@Service
@Profile("!migrate & !seed")
public class ReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);

    static final String Q1_SQL = """
        SELECT COUNT(*) FROM (
          SELECT t.id
          FROM ledger_transactions t LEFT JOIN ledger_entries e ON e.transaction_id=t.id
          GROUP BY t.id,t.amount_minor
          HAVING COUNT(e.account_id)<>2 OR SUM(e.delta_minor)<>0
              OR MAX(e.delta_minor)<>t.amount_minor OR MIN(e.delta_minor)<>-t.amount_minor
        ) q1
        """;

    static final String Q2_SQL = """
        SELECT COUNT(*) FROM (
          SELECT a.id
          FROM accounts a LEFT JOIN ledger_entries e ON e.account_id=a.id
          GROUP BY a.id,a.opening_minor,a.balance_minor
          HAVING a.balance_minor<>a.opening_minor+COALESCE(SUM(e.delta_minor),0)
              OR a.balance_minor<0
        ) q2
        """;

    static final String Q3_SQL = """
        SELECT COUNT(*) FROM (
          WITH totals AS (
            SELECT contract_id,SUM(amount_minor) AS agreed,
              SUM(CASE WHEN status IN ('PENDING','SUBMITTED','IN_TRANSIT','DELIVERED_PENDING_INSPECTION','DISPUTED')
                       THEN amount_minor ELSE 0 END) AS held,
              SUM(CASE WHEN status<>'PENDING' THEN 1 ELSE 0 END) AS touched
            FROM milestones GROUP BY contract_id
          )
          SELECT c.id FROM contracts c
          LEFT JOIN totals m ON m.contract_id=c.id
          LEFT JOIN accounts a ON a.contract_id=c.id
          LEFT JOIN ledger_transactions f ON f.funding_contract_id=c.id
          WHERE a.id IS NULL OR m.agreed IS NULL OR m.agreed<>c.total_minor
           OR (c.status IN ('CREATED','ACCEPTED')
               AND (f.id IS NOT NULL OR a.balance_minor<>0 OR m.touched<>0))
           OR (c.status IN ('ACTIVE','CLOSED')
               AND (f.id IS NULL OR f.amount_minor<>c.total_minor OR a.balance_minor<>m.held))
           OR (c.status='CLOSED' AND m.held<>0)
           OR (c.status='ACTIVE' AND m.held=0)
        ) q3
        """;

    static final String Q4_SQL = """
        SELECT COUNT(*) FROM (
          SELECT m.id FROM milestones m
          LEFT JOIN ledger_transactions t ON t.milestone_id=m.id
          LEFT JOIN disputes d ON d.milestone_id=m.id
          LEFT JOIN delivery_proofs p ON p.milestone_id=m.id
          LEFT JOIN shipments s ON s.milestone_id=m.id
          WHERE (m.status IN ('PENDING','SUBMITTED','IN_TRANSIT','DELIVERED_PENDING_INSPECTION','DISPUTED') AND t.id IS NOT NULL)
           OR (m.status IN ('RELEASED','REFUNDED') AND
               (t.id IS NULL OR t.amount_minor<>m.amount_minor OR
                t.kind<>CASE WHEN m.status='RELEASED' THEN 'RELEASE' ELSE 'REFUND' END))
           OR (m.status='DISPUTED' AND COALESCE(d.status,'')<>'OPEN')
           OR (d.status='OPEN' AND m.status<>'DISPUTED')
           OR (d.status='RESOLVED' AND (t.id IS NULL OR d.decision<>t.kind))
           OR (m.status='REFUNDED' AND d.id IS NULL)
           OR (m.verification_mode='IN_PERSON_QR' AND (
                 s.milestone_id IS NOT NULL
              OR m.inspection_window_seconds IS NOT NULL
              OR m.status IN ('IN_TRANSIT','DELIVERED_PENDING_INSPECTION')
              OR (m.status='RELEASED' AND d.id IS NULL AND p.consumed_at IS NULL)
           ))
           OR (m.verification_mode='SHIPPED_PARCEL' AND (
                 p.milestone_id IS NOT NULL
              OR m.status='SUBMITTED'
              OR (m.status='PENDING' AND s.milestone_id IS NOT NULL)
              OR (m.inspection_window_seconds IS NOT NULL AND s.milestone_id IS NOT NULL AND s.inspection_window_seconds<>m.inspection_window_seconds)
              OR (m.status='IN_TRANSIT' AND (s.milestone_id IS NULL OR s.delivery_status NOT IN ('IN_TRANSIT','LOST','RTO') OR s.confirmed_at IS NOT NULL))
              OR (m.status='DELIVERED_PENDING_INSPECTION' AND (s.milestone_id IS NULL OR s.delivery_status<>'DELIVERED' OR s.delivered_at IS NULL OR s.inspection_expires_at IS NULL OR s.confirmed_at IS NOT NULL))
              OR (m.status='RELEASED' AND d.id IS NULL AND (s.milestone_id IS NULL OR s.delivery_status<>'DELIVERED' OR s.confirmed_at IS NULL OR s.release_source NOT IN ('CLIENT_CONFIRM','AUTO_RELEASE')))
              OR (m.status='DISPUTED' AND s.milestone_id IS NULL)
              OR (d.id IS NOT NULL AND s.confirmed_at IS NOT NULL)
              OR (s.release_source='AUTO_RELEASE' AND (s.confirmed_at IS NULL OR s.inspection_expires_at IS NULL OR s.confirmed_at<s.inspection_expires_at))
           ))
           OR (p.consumed_at IS NOT NULL AND
               (m.status<>'RELEASED' OR d.id IS NOT NULL OR p.consumed_at>=p.expires_at))
           OR (d.id IS NOT NULL AND p.milestone_id IS NOT NULL AND p.revoked_at IS NULL)
        ) q4
        """;

    static final String Q5_SQL = """
        SELECT COUNT(*) FROM (
          SELECT t.id FROM ledger_transactions t
          LEFT JOIN milestones m ON m.id=t.milestone_id
          JOIN contracts c ON c.id=COALESCE(t.funding_contract_id,m.contract_id)
          JOIN ledger_entries e ON e.transaction_id=t.id
          JOIN accounts a ON a.id=e.account_id
          WHERE CASE
           WHEN t.kind='FUND' AND e.delta_minor<0 THEN a.owner_id IS NULL OR a.owner_id<>c.client_id
           WHEN t.kind='FUND' OR e.delta_minor<0 THEN a.contract_id IS NULL OR a.contract_id<>c.id
           WHEN t.kind='REFUND' THEN a.owner_id IS NULL OR a.owner_id<>c.client_id
           ELSE a.owner_id IS NULL OR a.owner_id<>c.worker_id END
        ) q5
        """;

    static final String Q6_SQL = """
        SELECT COUNT(*) FROM (
          SELECT k.actor_id,k.operation_id FROM idempotency_keys k
          LEFT JOIN ledger_transactions t ON t.actor_id=k.actor_id AND t.operation_id=k.operation_id
          WHERE k.http_status IS NULL OR k.response_body IS NULL
           OR COALESCE(k.response_body->>'operationId','')<>CAST(k.operation_id AS TEXT)
           OR COALESCE(k.response_body->>'transactionId','')<>COALESCE(CAST(t.id AS TEXT),'')
        ) q6
        """;

    private final JdbcTemplate jdbc;
    private final PlatformTransactionManager txManager;
    private final ObjectMapper objectMapper;
    private final CommandMetrics metrics;
    private final boolean scheduleEnabled;

    public ReconciliationService(
        JdbcTemplate jdbc,
        PlatformTransactionManager txManager,
        ObjectMapper objectMapper,
        CommandMetrics metrics,
        com.splitgrid.config.AppProperties props
    ) {
        this.jdbc = jdbc;
        this.txManager = txManager;
        this.objectMapper = objectMapper;
        this.metrics = metrics;
        this.scheduleEnabled = props.reconciliation().scheduleEnabled();
    }

    public ReliabilityDtos.ReconciliationReport runAndPersist() {
        try {
            // Single consistent read snapshot across Q1-Q6.
            TransactionTemplate readTx = new TransactionTemplate(txManager);
            readTx.setReadOnly(true);
            readTx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
            readTx.setTimeout(5);

            ReliabilityDtos.ReconciliationReport report = readTx.execute(status -> {
                int q1 = count(Q1_SQL);
                int q2 = count(Q2_SQL);
                int q3 = count(Q3_SQL);
                int q4 = count(Q4_SQL);
                int q5 = count(Q5_SQL);
                int q6 = count(Q6_SQL);
                Instant checkedAt = jdbc.queryForObject("SELECT clock_timestamp()", Timestamp.class).toInstant();
                ReliabilityDtos.ReconciliationCounts counts = new ReliabilityDtos.ReconciliationCounts(q1, q2, q3, q4, q5, q6);
                return new ReliabilityDtos.ReconciliationReport(checkedAt, counts.total(), counts);
            });
            if (report == null) {
                throw new IllegalStateException("Reconciliation snapshot returned null.");
            }

            metrics.setReconciliationViolations(report.violationCount());
            persistRun(report);
            if (report.violationCount() > 0) {
                log.error("reconciliation_violation total={} Q1={} Q2={} Q3={} Q4={} Q5={} Q6={}",
                    report.violationCount(),
                    report.counts().Q1(), report.counts().Q2(), report.counts().Q3(),
                    report.counts().Q4(), report.counts().Q5(), report.counts().Q6());
            }
            return report;
        } catch (Exception ex) {
            log.warn("reconciliation_unavailable type={}", ex.getClass().getSimpleName());
            throw new ApiException(
                ApiErrorCode.REPORT_UNAVAILABLE,
                "Reconciliation scan could not complete on a consistent snapshot."
            );
        }
    }

    @Scheduled(fixedDelayString = "${app.reconciliation.fixed-delay-millis:5000}", initialDelay = 5000)
    public void scheduledRun() {
        if (!scheduleEnabled) {
            return;
        }
        try {
            runAndPersist();
        } catch (ApiException ex) {
            // Logged in runAndPersist; never crash scheduler thread.
        }
    }

    private void persistRun(ReliabilityDtos.ReconciliationReport report) {
        try {
            String countsJson = objectMapper.writeValueAsString(report.counts().asMap());
            TransactionTemplate writeTx = new TransactionTemplate(txManager);
            writeTx.setTimeout(3);
            writeTx.executeWithoutResult(status -> jdbc.update(
                """
                INSERT INTO reconciliation_runs (id, checked_at, violation_count, counts)
                VALUES (?, ?, ?, CAST(? AS jsonb))
                """,
                UUID.randomUUID(),
                Timestamp.from(report.checkedAt()),
                report.violationCount(),
                countsJson
            ));
        } catch (JsonProcessingException | RuntimeException ex) {
            log.warn("reconciliation_persist_failed type={}", ex.getClass().getSimpleName());
        }
    }

    private int count(String sql) {
        Integer result = jdbc.queryForObject(sql, Integer.class);
        return result == null ? 0 : result;
    }
}
