package com.splitgrid.dispute;

public final class DisputeEnums {

    private DisputeEnums() {}

    public enum Reason {
        MISSING_ITEMS,
        QUALITY,
        OTHER;

        public Queue routeToQueue() {
            return switch (this) {
                case MISSING_ITEMS, QUALITY -> Queue.DELIVERY;
                case OTHER -> Queue.GENERAL;
            };
        }
    }

    public enum Queue {
        DELIVERY,
        GENERAL
    }

    public enum Status {
        OPEN,
        RESOLVED
    }

    public enum Decision {
        RELEASE,
        REFUND
    }
}
