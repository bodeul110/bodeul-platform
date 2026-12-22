package com.example.bodeul.ui.profile;

import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.BookingPaymentMethod;
import com.example.bodeul.domain.model.BookingPaymentStatus;
import com.example.bodeul.ui.booking.BookingAppointmentDateTime;

import java.util.ArrayList;
import java.util.List;

/** 예약의 금액과 결제 상태만 남긴다. 카드 정보나 결제 원장을 뜻하지 않는다. */
record PaymentHistoryEntry(String id, String manager, String hospital, String meeting,
                           BookingPaymentMethod method, BookingPaymentStatus status,
                           int price, boolean canceled) {
    static List<PaymentHistoryEntry> from(List<AppointmentRequest> requests) {
        List<PaymentHistoryEntry> entries = new ArrayList<>();
        for (AppointmentRequest request : requests) {
            if (request == null || text(request.getId()).isEmpty()) continue;
            BookingPaymentMethod method = BookingPaymentMethod.fromValue(request.getPaymentMethodCode());
            BookingPaymentStatus status = BookingPaymentStatus.fromValue(request.getPaymentStatusCode());
            if (method == BookingPaymentMethod.UNKNOWN && status == BookingPaymentStatus.UNKNOWN) continue;
            entries.add(new PaymentHistoryEntry(request.getId(), text(request.getManagerName()),
                    text(request.getHospitalName()),
                    BookingAppointmentDateTime.display(request.getAppointmentAt(), "yyyy.MM.dd HH:mm"),
                    method, status, request.getFinalPrice(), request.getStatus() == AppointmentStatus.CANCELED));
        }
        return entries;
    }

    // 예약 취소만으로 입금 취소나 환불을 단정하지 않는다. 완료된 결제·환불 기록은 그대로 표시한다.
    boolean obsoleteAfterCancellation() {
        return canceled && switch (status) {
            case AWAITING_DEPOSIT, PREVIEW_MATCHING, PREVIEW_DEPOSIT_DUE, DEFERRED, PENDING, UNKNOWN -> true;
            default -> false;
        };
    }

    private static String text(String value) {
        return value == null ? "" : value.trim();
    }
}
