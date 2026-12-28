package com.splitgrid.shipment;

import com.splitgrid.common.ApiErrorCode;
import com.splitgrid.common.ApiException;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Anti-ghosting worker for SHIPPED_PARCEL milestones.
 * Polls a bounded batch of due shipments whose inspection window expired without client
 * confirmation or dispute, continuing past any row that defers or fails to avoid
 * head-of-line blocking. Releases funds via ShipmentService.autoReleaseExpired
 * (deterministic idempotency key + ISOLATION_SERIALIZABLE + uq_settlement).
 */
@Component
@Profile("!migrate & !seed")
@ConditionalOnProperty(name = "app.shipment.auto-release-enabled", havingValue = "true")
public class InspectionAutoReleaseWorker {

    static final int BATCH_LIMIT = 10;

    private static final Logger log = LoggerFactory.getLogger(InspectionAutoReleaseWorker.class);

    private final JdbcTemplate jdbc;
    private final ShipmentService shipmentService;

    public InspectionAutoReleaseWorker(JdbcTemplate jdbc, ShipmentService shipmentService) {
        this.jdbc = jdbc;
        this.shipmentService = shipmentService;
    }

    @Scheduled(fixedDelayString = "${app.shipment.auto-release-poll-millis:5000}", initialDelay = 5000)
    public void pollAndRelease() {
        processDueShipments();
    }

    public int processDueShipments() {
        List<UUID> due;
        try {
            due = jdbc.query(
                """
                SELECT s.milestone_id
                FROM shipments s
                JOIN milestones m ON m.id = s.milestone_id
                WHERE m.verification_mode = 'SHIPPED_PARCEL'
                  AND m.status = 'DELIVERED_PENDING_INSPECTION'
                  AND s.delivery_status = 'DELIVERED'
                  AND s.confirmed_at IS NULL
                  AND s.inspection_expires_at <= clock_timestamp()
                ORDER BY s.inspection_expires_at ASC
                LIMIT ?
                """,
                (rs, i) -> UUID.fromString(rs.getString(1)),
                BATCH_LIMIT
            );
        } catch (Exception ex) {
            log.warn("shipment_auto_release_poll_error type={}", ex.getClass().getSimpleName());
            return 0;
        }

        int released = 0;
        for (UUID milestoneId : due) {
            try {
                shipmentService.autoReleaseExpired(milestoneId);
                released++;
                log.info("shipment_auto_released milestoneId={}", milestoneId);
            } catch (ApiException ex) {
                if (ex.code() == ApiErrorCode.STATE_CONFLICT) {
                    // Client confirmed or disputed concurrently; continue to remaining due shipments.
                    log.info("shipment_auto_release_skipped milestoneId={} reason={}", milestoneId, ex.getMessage());
                } else {
                    log.warn("shipment_auto_release_deferred milestoneId={} code={}", milestoneId, ex.code());
                }
            } catch (Exception ex) {
                log.warn("shipment_auto_release_error milestoneId={} type={}", milestoneId, ex.getClass().getSimpleName());
            }
        }
        return released;
    }
}
