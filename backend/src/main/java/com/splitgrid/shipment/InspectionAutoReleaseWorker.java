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
 * Polls for delivered shipments whose inspection window expired without client confirmation
 * or dispute, then releases funds through ShipmentService.autoReleaseExpired (deterministic
 * idempotency key + ISOLATION_SERIALIZABLE + uq_settlement).
 */
@Component
@Profile("!migrate & !seed")
@ConditionalOnProperty(name = "app.shipment.auto-release-enabled", havingValue = "true")
public class InspectionAutoReleaseWorker {

    private static final Logger log = LoggerFactory.getLogger(InspectionAutoReleaseWorker.class);

    private final JdbcTemplate jdbc;
    private final ShipmentService shipmentService;

    public InspectionAutoReleaseWorker(JdbcTemplate jdbc, ShipmentService shipmentService) {
        this.jdbc = jdbc;
        this.shipmentService = shipmentService;
    }

    @Scheduled(fixedDelayString = "${app.shipment.auto-release-poll-millis:5000}", initialDelay = 5000)
    public void pollAndRelease() {
        processOneDueShipment();
    }

    public boolean processOneDueShipment() {
        try {
            List<UUID> due = jdbc.query(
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
                LIMIT 1
                """,
                (rs, i) -> UUID.fromString(rs.getString(1))
            );
            if (due.isEmpty()) {
                return false;
            }
            UUID milestoneId = due.get(0);
            shipmentService.autoReleaseExpired(milestoneId);
            log.info("shipment_auto_released milestoneId={}", milestoneId);
            return true;
        } catch (ApiException ex) {
            if (ex.code() == ApiErrorCode.STATE_CONFLICT) {
                // Client confirmed or disputed concurrently; safe skip.
                log.info("shipment_auto_release_skipped reason={}", ex.getMessage());
                return false;
            }
            log.warn("shipment_auto_release_deferred code={}", ex.code());
            return false;
        } catch (Exception ex) {
            log.warn("shipment_auto_release_error type={}", ex.getClass().getSimpleName());
            return false;
        }
    }
}
