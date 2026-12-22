package com.example.bodeul.ui.profile;

import static org.junit.Assert.*;

import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.BookingPaymentMethod;
import com.example.bodeul.domain.model.BookingPaymentStatus;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class PaymentHistoryEntryTest {
    private static AppointmentRequest row(String id, String date, String method, String status) {
        return new AppointmentRequest(id, "p", null, "병원", "내과", date, "본관", "",
                AppointmentStatus.MATCHED, "m", "", "", "", "", "", "", "", "",
                "INDEPENDENT", "ONE_WAY", "ANY", method, "", 60000, 0, 0, 60000, status, "", "", "");
    }

    @Test public void unknownRecordsStayOutWithoutHidingOlderSingleFieldPayments() {
        AppointmentRequest known = row("a", "2027-01-09 12:30", "CARD", "");
        known.setManagerProfile("  김예시  ", "", "");
        List<PaymentHistoryEntry> items = PaymentHistoryEntry.from(Arrays.asList(null,
                row(" ", "", "CARD", ""), known, row("b", "", "", ""),
                row("c", "2027-02-30 12:00", "", "REFUNDED")));
        assertEquals(2, items.size());
        assertEquals("a", items.get(0).id());
        assertEquals("김예시", items.get(0).manager());
        assertEquals("2027.01.09 12:30", items.get(0).meeting());
        assertEquals(BookingPaymentStatus.UNKNOWN, items.get(0).status());
        assertEquals("c", items.get(1).id());
        assertEquals("", items.get(1).meeting());
        assertEquals(BookingPaymentStatus.REFUNDED, items.get(1).status());
    }

    @Test public void cancellationHidesPendingInstructionsButNotPaymentAndRefundHistory() {
        for (BookingPaymentStatus status : BookingPaymentStatus.values()) {
            PaymentHistoryEntry active = new PaymentHistoryEntry("a", "", "", "",
                    BookingPaymentMethod.BANK_TRANSFER, status, 50000, false);
            assertFalse(active.obsoleteAfterCancellation());
            PaymentHistoryEntry canceled = new PaymentHistoryEntry("b", "", "", "",
                    BookingPaymentMethod.BANK_TRANSFER, status, 50000, true);
            boolean wait = switch (status) {
                case AUTHORIZED, DEPOSIT_CONFIRMED, REFUND_REQUESTED, REFUNDED, REVIEW_REQUIRED,
                        CANCELED, PREVIEW_EXPIRED, PREVIEW_CARD_SIMULATED, PREVIEW_DEPOSIT_SIMULATED -> false;
                default -> true;
            };
            assertEquals(status.name(), wait, canceled.obsoleteAfterCancellation());
        }
    }
}
