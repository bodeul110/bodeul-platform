package com.example.bodeul.domain.model;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class SimulatedPaymentTest {
    @Test public void onlyCanceledSimulatedPaymentsHaveARefundAndRepeatedReadsAreStable() {
        for (BookingPaymentStatus status : BookingPaymentStatus.values()) {
            int amount = status == BookingPaymentStatus.PREVIEW_CARD_SIMULATED
                    || status == BookingPaymentStatus.PREVIEW_DEPOSIT_SIMULATED ? 40000 : 0;
            assertEquals(0, status.simulatedRefund(false, 40000));
            assertEquals(0, status.simulatedRefund(true, -1));
            assertEquals(amount, status.simulatedRefund(true, 40000));
            assertEquals(amount, status.simulatedRefund(true, 40000));
        }
    }
}
