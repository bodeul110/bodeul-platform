package com.example.bodeul.ui.booking;

import androidx.annotation.Nullable;

import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.BookingManagerGenderPreference;
import com.example.bodeul.domain.model.BookingPaymentMethod;
import com.example.bodeul.domain.model.BookingPaymentStatus;

final class BookingMatchEligibility {
    private BookingMatchEligibility() { }

    // 직접 매칭 조건만 제한한다. 기존 신청의 희망 성별이나 관리자 배정 조건을 임의로 바꾸지 않는다.
    static boolean supportsPreference(boolean preview, @Nullable AppointmentRequest editing,
                                      BookingPaymentMethod method, BookingManagerGenderPreference preference) {
        if (preference == BookingManagerGenderPreference.ANY) return true;
        if (editing != null) {
            return !BookingPaymentStatus.fromValue(editing.getPaymentStatusCode()).isPreview()
                    || preference.name().equals(editing.getManagerGenderPreferenceCode());
        }
        return !preview || !method.supportsMatchPaymentPreview();
    }
}
