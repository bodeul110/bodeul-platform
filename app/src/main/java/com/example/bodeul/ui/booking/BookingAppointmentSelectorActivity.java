package com.example.bodeul.ui.booking;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import com.example.bodeul.R;

/** 만남과 병원 예약 시각을 같은 서울 날짜로 반환한다. */
public class BookingAppointmentSelectorActivity extends AppCompatActivity implements BookingSchedulePicker.Listener {
    private static final String EXTRA_INITIAL_APPOINTMENT_AT = "initialAppointmentAt";
    private static final String EXTRA_SELECTED_APPOINTMENT_AT = "selectedAppointmentAt";
    private static final String EXTRA_HOSPITAL_AT = "hospitalAppointmentAt";
    private BookingSchedulePicker picker;

    public static Intent createIntent(Context context, @Nullable String appointmentAt) {
        return createIntent(context, appointmentAt, "");
    }

    public static Intent createIntent(Context context, @Nullable String appointmentAt, @Nullable String hospitalAt) {
        return new Intent(context, BookingAppointmentSelectorActivity.class)
                .putExtra(EXTRA_INITIAL_APPOINTMENT_AT, appointmentAt)
                .putExtra(EXTRA_HOSPITAL_AT, hospitalAt);
    }

    public static String parseHospitalResult(@Nullable Intent data) {
        String value = data == null ? null : data.getStringExtra(EXTRA_HOSPITAL_AT);
        return value == null ? "" : value;
    }

    public static String parseResult(@Nullable Intent data) {
        String value = data == null ? null : data.getStringExtra(EXTRA_SELECTED_APPOINTMENT_AT);
        return value == null ? "" : value;
    }

    @Override protected void onCreate(@Nullable Bundle savedInstanceState) {
        setTheme(R.style.Theme_Bodeul_FinalBooking);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_booking_appointment_selector);
        BookingSelectorInsets.apply(this, findViewById(R.id.bookingAppointmentSelectorRoot));
        picker = new BookingSchedulePicker(findViewById(R.id.bookingAppointmentSelectorRoot),
                getIntent().getStringExtra(EXTRA_INITIAL_APPOINTMENT_AT), parseHospitalResult(getIntent()),
                savedInstanceState, this);
        getSupportFragmentManager().setFragmentResultListener(BookingTimeSheet.RESULT, this, (key, result) ->
                picker.selectTime(result.getBoolean("hospital"), result.getInt("hour"), result.getInt("minute")));
    }

    @Override public void openWheel(int hour, int minute, int meetingMinutes) {
        String tag = meetingMinutes >= 0 ? "hospitalTime" : BookingTimeSheet.TAG;
        if (getSupportFragmentManager().isStateSaved()
                || getSupportFragmentManager().findFragmentByTag(tag) != null) return;
        BookingTimeSheet.create(hour, minute, meetingMinutes).show(getSupportFragmentManager(), tag);
    }

    @Override public void onSchedule(String meeting, String hospital) {
        setResult(RESULT_OK, new Intent().putExtra(EXTRA_SELECTED_APPOINTMENT_AT, meeting)
                .putExtra(EXTRA_HOSPITAL_AT, hospital));
        finish();
    }

    @Override public void close() { finish(); }

    @Override protected void onSaveInstanceState(Bundle outState) {
        picker.save(outState);
        super.onSaveInstanceState(outState);
    }
}
