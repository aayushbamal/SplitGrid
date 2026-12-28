package com.splitgrid.shipment;

import com.splitgrid.auth.ActorPrincipal;
import com.splitgrid.common.ApiErrorCode;
import com.splitgrid.common.ApiException;
import com.splitgrid.common.ReceiptResponse;
import com.splitgrid.common.UuidUtils;
import com.splitgrid.contract.ContractController;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.io.IOException;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("!migrate & !seed")
@RequestMapping("/api/v1")
public class ShipmentController {

    private final ShipmentService shipmentService;

    public ShipmentController(ShipmentService shipmentService) {
        this.shipmentService = shipmentService;
    }

    @PostMapping("/milestones/{id}/ship")
    public ResponseEntity<ReceiptResponse> ship(
        @AuthenticationPrincipal ActorPrincipal actor,
        @PathVariable("id") UUID id,
        @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
        @Valid @RequestBody ShipmentDtos.ShipMilestoneRequest request
    ) {
        UUID opId = UuidUtils.requireUuidV4Header(idempotencyKey);
        return ContractController.toResponse(shipmentService.shipMilestone(actor, id, opId, request));
    }

    @PostMapping("/milestones/{id}/courier-event")
    public ResponseEntity<ReceiptResponse> courierEvent(
        @AuthenticationPrincipal ActorPrincipal actor,
        @PathVariable("id") UUID id,
        @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
        @Valid @RequestBody ShipmentDtos.CourierEventRequest request
    ) {
        UUID opId = UuidUtils.requireUuidV4Header(idempotencyKey);
        return ContractController.toResponse(shipmentService.recordCourierEventAsAdmin(actor, id, opId, request));
    }

    @PostMapping("/milestones/{id}/confirm-delivery")
    public ResponseEntity<ReceiptResponse> confirmDelivery(
        @AuthenticationPrincipal ActorPrincipal actor,
        @PathVariable("id") UUID id,
        @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
        @Valid @RequestBody ShipmentDtos.ConfirmDeliveryRequest request
    ) {
        UUID opId = UuidUtils.requireUuidV4Header(idempotencyKey);
        return ContractController.toResponse(shipmentService.confirmDelivery(actor, id, opId, request));
    }

    @PostMapping("/webhooks/courier")
    public ResponseEntity<ReceiptResponse> courierWebhook(
        @RequestHeader(name = "X-Courier-Signature", required = false) String signature,
        HttpServletRequest request
    ) {
        byte[] rawBody;
        try {
            rawBody = request.getInputStream().readAllBytes();
        } catch (IOException ex) {
            throw new ApiException(ApiErrorCode.INVALID_INPUT, "Unable to read webhook request body.");
        }
        return ContractController.toResponse(
            shipmentService.processCourierWebhook(rawBody, signature, request.getRemoteAddr())
        );
    }
}
