package com.example.bodeul.ui.booking;

import android.content.Context;
import android.text.TextUtils;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.BookingPaymentMethod;
import com.example.bodeul.domain.model.BookingPaymentStatus;

import java.util.Locale;

/**
 * 예약 완료 화면에 필요한 표시 문구를 조합한다.
 */
public final class BookingCompletionCoordinator {
    private final Context context;

    public BookingCompletionCoordinator(Context context) {
        this.context = context;
    }

    public BookingCompletionScreenModel buildScreenModel(
            BookingCompletionSnapshot snapshot,
            boolean isUpdated
    ) {
        BookingCompletionDateTime.DisplayValue dateTime = BookingCompletionDateTime.format(
                snapshot.getAppointmentAt(),
                Locale.KOREA
        );
        String hospital = valueOrFallback(
                snapshot.getHospitalName(),
                R.string.booking_completion_hospital_pending
        );
        String department = valueOrFallback(
                snapshot.getDepartmentName(),
                R.string.booking_completion_department_pending
        );
        String date = valueOrFallback(
                dateTime.getDate(),
                R.string.booking_completion_schedule_pending
        );
        String note = valueOrFallback(
                snapshot.getSpecialNotes(),
                R.string.booking_completion_note_empty
        );

        BookingPresentationFormatter formatter = new BookingPresentationFormatter(context);
        String amount = formatter.formatPrice(snapshot.getFinalPrice());
        BookingPaymentMethod method = BookingPaymentMethod.fromValue(snapshot.getPaymentMethodCode());
        boolean awaitingMatch = !isUpdated && method.supportsMatchPaymentPreview()
                && BookingPaymentStatus.fromValue(snapshot.getPaymentStatusCode()) == BookingPaymentStatus.PREVIEW_MATCHING;
        String body = awaitingMatch
                ? context.getString(method == BookingPaymentMethod.CARD
                        ? R.string.match_payment_card_complete : R.string.match_payment_transfer_complete, amount)
                : context.getString(isUpdated ? R.string.booking_completion_body_updated : R.string.final_booking_completion_body);
        String visit = awaitingMatch ? BookingCompletionDateTime.compact(snapshot.getHospitalAppointmentAt()) : "";
        String meeting = BookingCompletionDateTime.compact(snapshot.getAppointmentAt());
        boolean paired = !visit.isEmpty() && !meeting.isEmpty();
        return new BookingCompletionScreenModel(
                context.getString(isUpdated
                        ? R.string.booking_completion_screen_title_updated
                        : R.string.booking_completion_screen_title_submitted),
                context.getString(isUpdated
                        ? R.string.final_booking_completion_updated_title
                        : R.string.final_booking_completion_title),
                body,
                hospital,
                department,
                paired ? context.getString(R.string.match_payment_meeting, meeting) : date,
                paired ? "" : BookingCompletionDateTime.schedule(context, dateTime.getTime(), snapshot.getHospitalAppointmentAt()),
                note,
                valueOrFallback(snapshot.getMeetingPlace(), R.string.final_booking_completion_meeting_pending),
                context.getString(R.string.final_booking_completion_payment_summary,
                        formatter.toPaymentMethodLabel(snapshot.getPaymentMethodCode()),
                        formatter.toPaymentStatusLabel(snapshot.getPaymentStatusCode())),
                amount,
                paired ? context.getString(R.string.match_payment_hospital_time, visit) : ""
        );
    }

    private String valueOrFallback(String value, int fallbackResId) {
        return TextUtils.isEmpty(value) ? context.getString(fallbackResId) : value;
    }
}
