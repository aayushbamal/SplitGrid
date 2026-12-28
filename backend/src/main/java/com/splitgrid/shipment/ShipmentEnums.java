package com.splitgrid.shipment;

public final class ShipmentEnums {

    private ShipmentEnums() {}

    public enum DeliveryStatus {
        IN_TRANSIT,
        DELIVERED,
        LOST,
        RTO
    }

    public enum CourierEventStatus {
        DELIVERED,
        LOST,
        RTO
    }

    public enum ReleaseSource {
        CLIENT_CONFIRM,
        AUTO_RELEASE
    }
}
