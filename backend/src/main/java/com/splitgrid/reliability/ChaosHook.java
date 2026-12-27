package com.splitgrid.reliability;

import com.splitgrid.common.ApiErrorCode;
import com.splitgrid.common.ApiException;
import com.splitgrid.config.AppProperties;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Lab-only one-shot chaos hooks matching SECURITY.md, TEST_PLAN.md (T06, T10), and DEMO_SCRIPT.md.
 * - Strictly disabled unless CHAOS_ENABLED=true in local lab environment.
 * - Cannot be activated by any HTTP parameter or network input.
 * - T10 barrier triggers only when ${CHAOS_SIGNAL_DIR}/arm_m2 exists, emits barrier.json with
 *   inet_server_addr(), consumes the arm file (one-shot), and waits max 3s for ${CHAOS_SIGNAL_DIR}/release.
 * - T06 response-loss hook triggers only when ${CHAOS_SIGNAL_DIR}/arm_drop_response exists (one-shot).
 */
@Component
public class ChaosHook {

    private static final Logger log = LoggerFactory.getLogger(ChaosHook.class);

    private final boolean enabled;
    private final Path signalDir;
    private final long maxWaitMillis;
    private final AtomicBoolean barrierFired = new AtomicBoolean(false);
    private final AtomicBoolean dropFired = new AtomicBoolean(false);

    public ChaosHook(AppProperties props) {
        this.enabled = props.chaos().enabled();
        this.signalDir = Path.of(props.chaos().signalDir());
        this.maxWaitMillis = Math.min(3000L, Math.max(100L, props.chaos().barrierMaxWaitMillis()));
    }

    public void onM2BeforeCommit(JdbcTemplate jdbc, UUID operationId) {
        if (!enabled) {
            return;
        }
        Path armFile = signalDir.resolve("arm_m2");
        if (!Files.exists(armFile) || !barrierFired.compareAndSet(false, true)) {
            return;
        }
        try {
            Files.deleteIfExists(armFile);
            var serverInfo = jdbc.queryForMap("SELECT host(inet_server_addr()) AS addr, inet_server_port() AS port");
            String serverAddr = String.valueOf(serverInfo.get("addr"));
            String payload = "{\"stage\":\"M2_PRE_COMMIT\",\"operationId\":\"" + operationId
                + "\",\"serverAddr\":\"" + serverAddr
                + "\",\"monotonicNanos\":" + System.nanoTime() + "}";
            Files.createDirectories(signalDir);
            Files.writeString(signalDir.resolve("barrier.json"), payload, StandardCharsets.UTF_8);
            log.warn("chaos_barrier_emitted stage=M2_PRE_COMMIT op={} serverAddr={}", operationId, serverAddr);

            Path releaseFile = signalDir.resolve("release");
            long deadline = System.currentTimeMillis() + maxWaitMillis;
            while (System.currentTimeMillis() < deadline) {
                if (Files.exists(releaseFile)) {
                    log.warn("chaos_barrier_released op={}", operationId);
                    return;
                }
                Thread.sleep(25L);
            }
            log.warn("chaos_barrier_timeout op={} maxWaitMs={}", operationId, maxWaitMillis);
        } catch (IOException ex) {
            log.warn("chaos_barrier_io_error op={}", operationId);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    public void afterCommitBeforeResponse(UUID operationId, Runnable recordUnknown) {
        if (!enabled) {
            return;
        }
        Path armDrop = signalDir.resolve("arm_drop_response");
        if (!Files.exists(armDrop) || !dropFired.compareAndSet(false, true)) {
            return;
        }
        try {
            Files.deleteIfExists(armDrop);
        } catch (IOException ignored) {
            // One-shot flag already flipped in memory.
        }
        recordUnknown.run();
        log.warn("chaos_drop_response_triggered op={}", operationId);
        throw new ApiException(
            ApiErrorCode.UNKNOWN_OUTCOME,
            "Simulated response loss after commit. Check payment status before retrying.",
            operationId
        );
    }
}
