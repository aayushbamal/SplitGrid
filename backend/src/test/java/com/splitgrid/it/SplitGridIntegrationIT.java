package com.splitgrid.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.splitgrid.auth.ActorPrincipal;
import com.splitgrid.auth.Role;
import com.splitgrid.command.CommandOutcome;
import com.splitgrid.common.ApiErrorCode;
import com.splitgrid.common.ApiException;
import com.splitgrid.contract.ContractDtos;
import com.splitgrid.contract.ContractService;
import com.splitgrid.contract.VerificationMode;
import com.splitgrid.dispute.DisputeDtos;
import com.splitgrid.dispute.DisputeEnums;
import com.splitgrid.dispute.DisputeService;
import com.splitgrid.proof.ProofDtos;
import com.splitgrid.proof.ProofService;
import com.splitgrid.reliability.OutboxWorker;
import com.splitgrid.reliability.ReconciliationService;
import com.splitgrid.shipment.CourierSignatureVerifier;
import com.splitgrid.shipment.ShipmentDtos;
import com.splitgrid.shipment.ShipmentEnums;
import com.splitgrid.shipment.ShipmentService;
import com.splitgrid.tools.SeedCommand;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.containers.YugabyteDBYSQLContainer;

/**
 * Full YugabyteDB integration tests executed with Maven profile `-Pintegration` (Docker required).
 * Covers core invariants and TEST_PLAN.md scenarios T01-T09, T13, and T15.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class SplitGridIntegrationIT {

    @Container
    static YugabyteDBYSQLContainer yb = new YugabyteDBYSQLContainer("yugabytedb/yugabyte:2024.2.12.0-b74")
        .withDatabaseName("splitgrid")
        .withUsername("yugabyte")
        .withPassword("yugabyte");

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry reg) {
        reg.add("spring.datasource.url", yb::getJdbcUrl);
        reg.add("spring.datasource.username", yb::getUsername);
        reg.add("spring.datasource.password", yb::getPassword);
        reg.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        reg.add("app.flyway.validate-on-boot", () -> "true");
        reg.add("app.reconciliation.schedule-enabled", () -> "false");
        reg.add("app.outbox.enabled", () -> "true");
        reg.add("app.jwt.signing-key", () -> "test-only-signing-key-at-least-32-bytes-long!!");
        reg.add("app.rate-limit.login-per-minute", () -> "1000");
        reg.add("app.rate-limit.proof-per-minute", () -> "1000");
        reg.add("app.rate-limit.financial-per-minute", () -> "1000");
        reg.add("app.rate-limit.webhook-per-minute", () -> "1000");
        reg.add("app.shipment.auto-release-enabled", () -> "false");
        reg.add("app.shipment.allow-short-inspection", () -> "true");
        reg.add("app.shipment.min-inspection-window-seconds", () -> "1");
        reg.add("app.shipment.webhook-secret", () -> "it-webhook-secret-value-at-least-32b");
    }

    @BeforeAll
    static void migrateAndSeed() {
        Flyway.configure()
            .dataSource(yb.getJdbcUrl(), yb.getUsername(), yb.getPassword())
            .locations("classpath:db/migration")
            .load()
            .migrate();
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired ContractService contractService;
    @Autowired ProofService proofService;
    @Autowired DisputeService disputeService;
    @Autowired ShipmentService shipmentService;
    @Autowired ReconciliationService reconciliation;
    @Autowired OutboxWorker outboxWorker;

    private final ActorPrincipal client = new ActorPrincipal(SeedCommand.CLIENT_ID, "client@example.test", Role.CLIENT, true);
    private final ActorPrincipal worker = new ActorPrincipal(SeedCommand.WORKER_ID, "worker@example.test", Role.WORKER, true);
    private final ActorPrincipal admin = new ActorPrincipal(SeedCommand.ADMIN_ID, "admin@example.test", Role.ADMIN, true);
    private final ActorPrincipal other = new ActorPrincipal(SeedCommand.OTHER_ID, "other@example.test", Role.CLIENT, true);

    private void ensureSeededFresh() {
        jdbc.update("DELETE FROM delivered_events");
        jdbc.update("DELETE FROM outbox_events");
        jdbc.update("DELETE FROM reconciliation_runs");
        jdbc.update("DELETE FROM audit_logs");
        jdbc.update("DELETE FROM ledger_entries");
        jdbc.update("DELETE FROM ledger_transactions");
        jdbc.update("DELETE FROM idempotency_keys");
        jdbc.update("DELETE FROM disputes");
        jdbc.update("DELETE FROM delivery_proofs");
        jdbc.update("DELETE FROM shipments");
        jdbc.update("DELETE FROM milestones");
        jdbc.update("DELETE FROM accounts");
        jdbc.update("DELETE FROM contracts");
        jdbc.update("DELETE FROM users WHERE email <> '" + SeedCommand.SYSTEM_EMAIL + "'");

        var enc = Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();
        jdbc.update("INSERT INTO users VALUES (?, 'client@example.test', ?, 'CLIENT', TRUE)", SeedCommand.CLIENT_ID, enc.encode("pw-c"));
        jdbc.update("INSERT INTO users VALUES (?, 'worker@example.test', ?, 'WORKER', TRUE)", SeedCommand.WORKER_ID, enc.encode("pw-w"));
        jdbc.update("INSERT INTO users VALUES (?, 'admin@example.test', ?, 'ADMIN', TRUE)", SeedCommand.ADMIN_ID, enc.encode("pw-a"));
        jdbc.update("INSERT INTO users VALUES (?, 'other@example.test', ?, 'CLIENT', TRUE)", SeedCommand.OTHER_ID, enc.encode("pw-o"));

        jdbc.update("INSERT INTO accounts VALUES (?, ?, NULL, 'WALLET', 2000000, 2000000)", SeedCommand.CLIENT_WALLET_ID, SeedCommand.CLIENT_ID);
        jdbc.update("INSERT INTO accounts VALUES (?, ?, NULL, 'WALLET', 0, 0)", SeedCommand.WORKER_WALLET_ID, SeedCommand.WORKER_ID);
        jdbc.update("INSERT INTO accounts VALUES (?, ?, NULL, 'WALLET', 0, 0)", SeedCommand.OTHER_WALLET_ID, SeedCommand.OTHER_ID);
    }

    private ContractDtos.CreateContractRequest marketDeliveryRequest() {
        Instant base = Instant.now().plus(2, ChronoUnit.DAYS);
        return new ContractDtos.CreateContractRequest(
            SeedCommand.WORKER_ID,
            "Market delivery",
            1_000_000L,
            List.of(
                new ContractDtos.MilestoneInput(300_000L, "Receive 30 sealed crates", base),
                new ContractDtos.MilestoneInput(400_000L, "Receive 40 sealed crates", base.plus(1, ChronoUnit.DAYS)),
                new ContractDtos.MilestoneInput(300_000L, "Receive 30 sealed crates", base.plus(2, ChronoUnit.DAYS))
            )
        );
    }

    @Test
    void t01_t03_t05_t08_t15_fullWorkedExampleAndReconciliation() {
        ensureSeededFresh();

        // Create -> Accept -> Fund
        CommandOutcome created = contractService.create(client, UUID.randomUUID(), marketDeliveryRequest());
        UUID contractId = created.receipt().contractId();
        assertThat(created.httpStatus()).isEqualTo(201);

        // T09: unrelated client cannot view contract
        assertThatThrownBy(() -> contractService.get(other, contractId))
            .isInstanceOf(ApiException.class)
            .extracting(e -> ((ApiException) e).code()).isEqualTo(ApiErrorCode.NOT_FOUND);

        contractService.accept(worker, contractId, UUID.randomUUID());

        // T02: duplicate funding under same key replays; different key conflicts
        UUID fundKey = UUID.randomUUID();
        CommandOutcome f1 = contractService.fund(client, contractId, fundKey);
        CommandOutcome fReplay = contractService.fund(client, contractId, fundKey);
        assertThat(fReplay.replayed()).isTrue();
        assertThat(fReplay.receipt().transactionId()).isEqualTo(f1.receipt().transactionId());
        assertThatThrownBy(() -> contractService.fund(client, contractId, UUID.randomUUID()))
            .isInstanceOf(ApiException.class)
            .extracting(e -> ((ApiException) e).code()).isEqualTo(ApiErrorCode.STATE_CONFLICT);

        ContractDtos.ContractResponse c = contractService.get(client, contractId);
        UUID m1 = c.milestones().get(0).id();
        UUID m2 = c.milestones().get(1).id();
        UUID m3 = c.milestones().get(2).id();

        // M1 submit + rotate QR (old invalid -> 422) + verify
        contractService.submitMilestone(worker, m1, UUID.randomUUID());
        ProofDtos.ProofResponse oldQr = proofService.issueQr(worker, m1);
        ProofDtos.ProofResponse liveQr = proofService.issueQr(worker, m1);
        assertThatThrownBy(() -> proofService.verifyAndRelease(client, m1, UUID.randomUUID(),
            new ProofDtos.VerifyMilestoneRequest(oldQr.token(), true)))
            .isInstanceOf(ApiException.class)
            .extracting(e -> ((ApiException) e).code()).isEqualTo(ApiErrorCode.PROOF_INVALID);

        UUID m1Key = UUID.randomUUID();
        CommandOutcome r1 = proofService.verifyAndRelease(client, m1, m1Key,
            new ProofDtos.VerifyMilestoneRequest(liveQr.token(), true));
        // T05: replay with same key succeeds; changed token returns KEY_REUSED
        CommandOutcome r1Replay = proofService.verifyAndRelease(client, m1, m1Key,
            new ProofDtos.VerifyMilestoneRequest(liveQr.token(), true));
        assertThat(r1Replay.replayed()).isTrue();
        assertThatThrownBy(() -> proofService.verifyAndRelease(client, m1, m1Key,
            new ProofDtos.VerifyMilestoneRequest(oldQr.token(), true)))
            .isInstanceOf(ApiException.class)
            .extracting(e -> ((ApiException) e).code()).isEqualTo(ApiErrorCode.KEY_REUSED);
        // Terminal milestone with new key returns 409 STATE_CONFLICT (even with wrong token)
        assertThatThrownBy(() -> proofService.verifyAndRelease(client, m1, UUID.randomUUID(),
            new ProofDtos.VerifyMilestoneRequest("bad", true)))
            .isInstanceOf(ApiException.class)
            .extracting(e -> ((ApiException) e).code()).isEqualTo(ApiErrorCode.STATE_CONFLICT);

        // M2 submit + issue + verify
        contractService.submitMilestone(worker, m2, UUID.randomUUID());
        ProofDtos.ProofResponse m2Qr = proofService.issueQr(worker, m2);
        proofService.verifyAndRelease(client, m2, UUID.randomUUID(),
            new ProofDtos.VerifyMilestoneRequest(m2Qr.token(), true));

        // M3 submit + dispute (MISSING_ITEMS -> DELIVERY) + refund
        contractService.submitMilestone(worker, m3, UUID.randomUUID());
        proofService.issueQr(worker, m3);
        CommandOutcome dOpen = disputeService.open(client, m3, UUID.randomUUID(),
            new DisputeDtos.OpenDisputeRequest(DisputeEnums.Reason.MISSING_ITEMS, "Short 5 crates"));
        assertThat(dOpen.httpStatus()).isEqualTo(201);
        UUID disputeId = dOpen.receipt().disputeId();
        assertThat(disputeService.list(admin, "OPEN", 20, null).items())
            .anyMatch(d -> d.id().equals(disputeId) && "DELIVERY".equals(d.queue()));

        CommandOutcome resolved = disputeService.resolve(admin, disputeId, UUID.randomUUID(),
            new DisputeDtos.ResolveDisputeRequest(DisputeEnums.Decision.REFUND, "Verified missing crates"));
        assertThat(resolved.receipt().contractStatus()).isEqualTo("CLOSED");

        // Verify worked example balances: client 1300000, escrow 0, worker 700000, 4 tx, 8 entries, Q1-Q6 = 0
        long clientBal = jdbc.queryForObject("SELECT balance_minor FROM accounts WHERE id = ?", Long.class, SeedCommand.CLIENT_WALLET_ID);
        long workerBal = jdbc.queryForObject("SELECT balance_minor FROM accounts WHERE id = ?", Long.class, SeedCommand.WORKER_WALLET_ID);
        assertThat(clientBal).isEqualTo(1_300_000L);
        assertThat(workerBal).isEqualTo(700_000L);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ledger_transactions", Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entries", Integer.class)).isEqualTo(8);

        var report = reconciliation.runAndPersist();
        assertThat(report.violationCount()).isZero();

        // T15: outbox worker delivers 4 events idempotently without adding ledger transactions
        while (outboxWorker.processOneDueEvent()) { /* drain */ }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM delivered_events", Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ledger_transactions", Integer.class)).isEqualTo(4);
    }

    @Test
    void t07_verifyVsDisputeRaceAllowsExactlyOneWinner() throws Exception {
        ensureSeededFresh();
        UUID cid = contractService.create(client, UUID.randomUUID(), marketDeliveryRequest()).receipt().contractId();
        contractService.accept(worker, cid, UUID.randomUUID());
        contractService.fund(client, cid, UUID.randomUUID());
        UUID m1 = contractService.get(client, cid).milestones().get(0).id();
        contractService.submitMilestone(worker, m1, UUID.randomUUID());
        ProofDtos.ProofResponse qr = proofService.issueQr(worker, m1);

        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger wins = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> fVerify = pool.submit(() -> {
                start.await();
                try {
                    proofService.verifyAndRelease(client, m1, UUID.randomUUID(),
                        new ProofDtos.VerifyMilestoneRequest(qr.token(), true));
                    wins.incrementAndGet();
                } catch (ApiException expected) { /* lost race */ }
                return null;
            });
            Future<?> fDispute = pool.submit(() -> {
                start.await();
                try {
                    disputeService.open(worker, m1, UUID.randomUUID(),
                        new DisputeDtos.OpenDisputeRequest(DisputeEnums.Reason.OTHER, "Race test"));
                    wins.incrementAndGet();
                } catch (ApiException expected) { /* lost race */ }
                return null;
            });
            start.countDown();
            fVerify.get();
            fDispute.get();
        } finally {
            pool.shutdownNow();
        }

        assertThat(wins.get()).isEqualTo(1);
        assertThat(reconciliation.runAndPersist().violationCount()).isZero();
    }

    @Test
    void t13_reconciliationDetectsAllSixDefectClassesIndividually() {
        // Clean baseline
        ensureSeededFresh();
        assertThat(reconciliation.runAndPersist().violationCount()).isZero();

        // Q2: Balance mismatch
        jdbc.update("UPDATE accounts SET balance_minor = balance_minor + 1 WHERE id = ?", SeedCommand.CLIENT_WALLET_ID);
        assertThat(reconciliation.runAndPersist().counts().Q2()).isGreaterThanOrEqualTo(1);

        // Prepare funded contract for Q1, Q3, Q4, Q5, Q6 defect injections
        ensureSeededFresh();
        UUID cid = contractService.create(client, UUID.randomUUID(), marketDeliveryRequest()).receipt().contractId();
        contractService.accept(worker, cid, UUID.randomUUID());
        contractService.fund(client, cid, UUID.randomUUID());
        UUID m1 = contractService.get(client, cid).milestones().get(0).id();
        contractService.submitMilestone(worker, m1, UUID.randomUUID());
        ProofDtos.ProofResponse qr = proofService.issueQr(worker, m1);
        proofService.verifyAndRelease(client, m1, UUID.randomUUID(), new ProofDtos.VerifyMilestoneRequest(qr.token(), true));

        // Q1: Missing ledger entry
        UUID releaseTxId = jdbc.queryForObject("SELECT id FROM ledger_transactions WHERE kind = 'RELEASE'", UUID.class);
        jdbc.update("DELETE FROM ledger_entries WHERE transaction_id = ? AND delta_minor > 0", releaseTxId);
        assertThat(reconciliation.runAndPersist().counts().Q1()).isGreaterThanOrEqualTo(1);

        // Q3: Wrong escrow balance (restore entry first via clean reset)
        ensureSeededFresh();
        cid = contractService.create(client, UUID.randomUUID(), marketDeliveryRequest()).receipt().contractId();
        contractService.accept(worker, cid, UUID.randomUUID());
        contractService.fund(client, cid, UUID.randomUUID());
        jdbc.update("UPDATE accounts SET balance_minor = balance_minor - 10 WHERE contract_id = ?", cid);
        assertThat(reconciliation.runAndPersist().counts().Q3()).isGreaterThanOrEqualTo(1);

        // Q4: Released milestone missing consumed proof
        ensureSeededFresh();
        cid = contractService.create(client, UUID.randomUUID(), marketDeliveryRequest()).receipt().contractId();
        contractService.accept(worker, cid, UUID.randomUUID());
        contractService.fund(client, cid, UUID.randomUUID());
        m1 = contractService.get(client, cid).milestones().get(0).id();
        contractService.submitMilestone(worker, m1, UUID.randomUUID());
        qr = proofService.issueQr(worker, m1);
        proofService.verifyAndRelease(client, m1, UUID.randomUUID(), new ProofDtos.VerifyMilestoneRequest(qr.token(), true));
        jdbc.update("UPDATE delivery_proofs SET consumed_at = NULL WHERE milestone_id = ?", m1);
        assertThat(reconciliation.runAndPersist().counts().Q4()).isGreaterThanOrEqualTo(1);

        // Q5: Swapped destination account (credit OTHER wallet instead of WORKER wallet)
        ensureSeededFresh();
        cid = contractService.create(client, UUID.randomUUID(), marketDeliveryRequest()).receipt().contractId();
        contractService.accept(worker, cid, UUID.randomUUID());
        contractService.fund(client, cid, UUID.randomUUID());
        m1 = contractService.get(client, cid).milestones().get(0).id();
        contractService.submitMilestone(worker, m1, UUID.randomUUID());
        qr = proofService.issueQr(worker, m1);
        proofService.verifyAndRelease(client, m1, UUID.randomUUID(), new ProofDtos.VerifyMilestoneRequest(qr.token(), true));
        releaseTxId = jdbc.queryForObject("SELECT id FROM ledger_transactions WHERE kind = 'RELEASE'", UUID.class);
        jdbc.update("UPDATE ledger_entries SET account_id = ? WHERE transaction_id = ? AND delta_minor > 0",
            SeedCommand.OTHER_WALLET_ID, releaseTxId);
        assertThat(reconciliation.runAndPersist().counts().Q5()).isGreaterThanOrEqualTo(1);

        // Q6: Committed provisional key with null http_status and response_body
        ensureSeededFresh();
        jdbc.update("INSERT INTO idempotency_keys (actor_id, operation_id, request_hash, http_status, response_body) VALUES (?, ?, 'hash', NULL, NULL)",
            SeedCommand.CLIENT_ID, UUID.randomUUID());
        assertThat(reconciliation.runAndPersist().counts().Q6()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void shippedParcelLifecycleAutoReleaseWebhookReplayAndLostDispute() throws Exception {
        ensureSeededFresh();
        Instant base = Instant.now().plus(3, ChronoUnit.DAYS);
        ContractDtos.CreateContractRequest portraitReq = new ContractDtos.CreateContractRequest(
            SeedCommand.WORKER_ID,
            "Remote portrait parcel",
            1_000_000L,
            List.of(
                new ContractDtos.MilestoneInput(500_000L, "Portrait dispatch batch 1", base, VerificationMode.SHIPPED_PARCEL, 60L),
                new ContractDtos.MilestoneInput(500_000L, "Portrait parcel batch 2", base.plus(2, ChronoUnit.DAYS), VerificationMode.SHIPPED_PARCEL, 1L)
            )
        );
        UUID cid = contractService.create(client, UUID.randomUUID(), portraitReq).receipt().contractId();
        contractService.accept(worker, cid, UUID.randomUUID());
        contractService.fund(client, cid, UUID.randomUUID());
        List<ContractDtos.MilestoneResponse> ms = contractService.get(client, cid).milestones();
        UUID m1 = ms.get(0).id();
        UUID m2 = ms.get(1).id();

        // QR endpoints reject SHIPPED_PARCEL milestones cleanly.
        assertThatThrownBy(() -> contractService.submitMilestone(worker, m1, UUID.randomUUID()))
            .isInstanceOf(ApiException.class)
            .extracting(e -> ((ApiException) e).code())
            .isEqualTo(ApiErrorCode.STATE_CONFLICT);
        assertThatThrownBy(() -> proofService.issueQr(worker, m1))
            .isInstanceOf(ApiException.class)
            .extracting(e -> ((ApiException) e).code())
            .isEqualTo(ApiErrorCode.STATE_CONFLICT);

        // Dispatch both milestones with tracking numbers (inspection window is locked from contract terms).
        shipmentService.shipMilestone(worker, m1, UUID.randomUUID(),
            new ShipmentDtos.ShipMilestoneRequest("India Post", "EK123456789IN", "Foam packed"));
        shipmentService.shipMilestone(worker, m2, UUID.randomUUID(),
            new ShipmentDtos.ShipMilestoneRequest("BlueDart", "BD987654321IN", "Bubble wrap"));

        // Signed courier webhook marks M1 DELIVERED; replay returns replayed=true.
        byte[] hookBody = ("{\"eventId\":\"evt-m1-deliv\",\"milestoneId\":\"" + m1
            + "\",\"trackingNumber\":\"EK123456789IN\",\"status\":\"DELIVERED\"}").getBytes(StandardCharsets.UTF_8);
        String sig = CourierSignatureVerifier.sign(hookBody, "it-webhook-secret-value-at-least-32b");
        CommandOutcome hook1 = shipmentService.processCourierWebhook(hookBody, sig, "127.0.0.1");
        assertThat(hook1.receipt().milestoneStatus()).isEqualTo("DELIVERED_PENDING_INSPECTION");
        assertThat(hook1.replayed()).isFalse();
        assertThat(shipmentService.processCourierWebhook(hookBody, sig, "127.0.0.1").replayed()).isTrue();

        // Client confirms M1 without QR.
        CommandOutcome confirm = shipmentService.confirmDelivery(client, m1, UUID.randomUUID(),
            new ShipmentDtos.ConfirmDeliveryRequest(true));
        assertThat(confirm.receipt().milestoneStatus()).isEqualTo("RELEASED");
        assertThat(confirm.receipt().amountMinor()).isEqualTo(500_000L);

        // Admin marks M2 DELIVERED with 1s inspection window; wait and run auto-release.
        shipmentService.recordCourierEventAsAdmin(admin, m2, UUID.randomUUID(),
            new ShipmentDtos.CourierEventRequest("evt-m2-deliv", ShipmentEnums.CourierEventStatus.DELIVERED));
        Thread.sleep(1200L);
        CommandOutcome autoRel = shipmentService.autoReleaseExpired(m2);
        assertThat(autoRel.receipt().contractStatus()).isEqualTo("CLOSED");
        assertThat(autoRel.receipt().milestoneStatus()).isEqualTo("RELEASED");
        assertThat(shipmentService.autoReleaseExpired(m2).replayed()).isTrue();

        assertThat(reconciliation.runAndPersist().violationCount()).isZero();

        // Verify LOST shipment can be disputed and refunded cleanly.
        ContractDtos.CreateContractRequest lostReq = new ContractDtos.CreateContractRequest(
            SeedCommand.WORKER_ID,
            "Lost parcel check",
            300_000L,
            List.of(new ContractDtos.MilestoneInput(300_000L, "Framed canvas parcel", base, VerificationMode.SHIPPED_PARCEL, 60L))
        );
        UUID lostCid = contractService.create(client, UUID.randomUUID(), lostReq).receipt().contractId();
        contractService.accept(worker, lostCid, UUID.randomUUID());
        contractService.fund(client, lostCid, UUID.randomUUID());
        UUID lm = contractService.get(client, lostCid).milestones().get(0).id();
        shipmentService.shipMilestone(worker, lm, UUID.randomUUID(),
            new ShipmentDtos.ShipMilestoneRequest("Delhivery", "DL11223344", null));
        shipmentService.recordCourierEventAsAdmin(admin, lm, UUID.randomUUID(),
            new ShipmentDtos.CourierEventRequest("evt-lost-1", ShipmentEnums.CourierEventStatus.LOST));
        UUID did = disputeService.open(client, lm, UUID.randomUUID(),
            new DisputeDtos.OpenDisputeRequest(DisputeEnums.Reason.MISSING_ITEMS, "Courier marked parcel LOST")).receipt().disputeId();
        CommandOutcome refund = disputeService.resolve(admin, did, UUID.randomUUID(),
            new DisputeDtos.ResolveDisputeRequest(DisputeEnums.Decision.REFUND, "Confirmed lost in transit"));
        assertThat(refund.receipt().milestoneStatus()).isEqualTo("REFUNDED");
        assertThat(refund.receipt().contractStatus()).isEqualTo("CLOSED");
        assertThat(reconciliation.runAndPersist().violationCount()).isZero();
    }
}
