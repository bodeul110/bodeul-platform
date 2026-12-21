package com.example.bodeul.ui.booking;

import android.app.Dialog;
import android.content.Context;
import android.view.View;
import android.view.WindowManager;
import com.example.bodeul.R;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import java.util.function.BiConsumer;

/** 보호자 수신함은 화면을 벗어나면 초안을 지운다. 일정도 같은 화면 안에서만 선택한다. */
final class GuardianScheduleDialog extends Dialog implements BookingSchedulePicker.Listener {
    private final BookingSchedulePicker picker;
    private final BiConsumer<String, String> accept;
    private BottomSheetDialog time;

    GuardianScheduleDialog(Context context, String meeting, String hospital, BiConsumer<String, String> accept) {
        super(context, R.style.Theme_Bodeul_FinalBooking);
        this.accept = accept;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        setContentView(R.layout.activity_booking_appointment_selector);
        View root = findViewById(R.id.bookingAppointmentSelectorRoot);
        root.setSaveFromParentEnabled(false);
        BookingSelectorInsets.apply(getWindow(), root);
        picker = new BookingSchedulePicker(root, meeting, hospital, null, this);
    }

    @Override public void openWheel(int hour, int minute, int meetingMinutes) {
        if (!isShowing() || time != null && time.isShowing()) return;
        BottomSheetDialog sheet = new BottomSheetDialog(getContext());
        sheet.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        sheet.setContentView(R.layout.sheet_booking_time);
        View root = sheet.findViewById(R.id.bookingTimeRoot);
        root.setSaveFromParentEnabled(false);
        new BookingTimeWheel(root, hour, minute, minute, meetingMinutes, sheet::dismiss,
                (h, m) -> picker.selectTime(meetingMinutes >= 0, h, m));
        time = sheet;
        sheet.show();
        BookingSelectorSheet.configure(sheet, BookingTimeSheet.HEIGHT_DP);
    }

    @Override public void onSchedule(String meeting, String hospital) {
        if (isShowing()) accept.accept(meeting, hospital);
        dismiss();
    }

    @Override public void close() { dismiss(); }

    @Override public void dismiss() {
        if (time != null) time.dismiss();
        time = null;
        super.dismiss();
    }
}
