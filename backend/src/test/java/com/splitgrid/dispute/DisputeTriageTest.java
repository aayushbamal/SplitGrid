package com.splitgrid.dispute;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DisputeTriageTest {

    @Test
    void routesReasonsDeterministically() {
        assertThat(DisputeEnums.Reason.MISSING_ITEMS.routeToQueue()).isEqualTo(DisputeEnums.Queue.DELIVERY);
        assertThat(DisputeEnums.Reason.QUALITY.routeToQueue()).isEqualTo(DisputeEnums.Queue.DELIVERY);
        assertThat(DisputeEnums.Reason.OTHER.routeToQueue()).isEqualTo(DisputeEnums.Queue.GENERAL);
    }
}
