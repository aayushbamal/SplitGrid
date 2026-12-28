package com.splitgrid.shipment;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public final class ShipmentDtos {

    private ShipmentDtos() {}

    public record ShipMilestoneRequest(
        @NotBlank @Size(max = 80) String courierName,
        @NotBlank @Size(min = 3, max = 80) String trackingNumber,
        @Size(max = 500) String dispatchNote,
        Long inspectionWindowSeconds
    ) {}

    public record CourierEventRequest(
        @NotBlank @Size(min = 3, max = 100) String eventId,
        @NotNull ShipmentEnums.CourierEventStatus status
    ) {}

    public record CourierWebhookPayload(
        @NotBlank @Size(min = 3, max = 100) String eventId,
        @NotNull UUID milestoneId,
        @NotBlank @Size(min = 3, max = 80) String trackingNumber,
        @NotNull ShipmentEnums.CourierEventStatus status
    ) {}

    public record ConfirmDeliveryRequest(
        @NotNull Boolean confirmed
    ) {}
}
