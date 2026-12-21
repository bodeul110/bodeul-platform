package com.example.bodeul.ui.booking;

import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import com.example.bodeul.R;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

/** 환자와 보호자가 같은 달력과 시간 경계를 사용하며, 두 시각이 모두 확정돼야 전달한다. */
final class BookingSchedulePicker {
    interface Listener {
        void openWheel(int hour, int minute, int meetingMinutes);
        void onSchedule(String meeting, String hospital);
        void close();
    }

    private final View root;
    private final Listener listener;
    private final Calendar displayedMonth;
    private final BookingScheduleCalendarBinder calendar;
    private Calendar selectedDate;
    private int selectedHour;
    private int selectedMinute;
    private boolean timeConfirmed;
    private int hospitalMinutes = -1;

    BookingSchedulePicker(View root, @Nullable String original, @Nullable String originalHospital,
                          @Nullable Bundle savedInstanceState, Listener listener) {
        this.root = root;
        this.listener = listener;
        Calendar initial = BookingAppointmentDateTime.resolveInitialSelection(original, System.currentTimeMillis());
        selectedDate = (Calendar) initial.clone();
        displayedMonth = (Calendar) initial.clone();
        selectedHour = initial.get(Calendar.HOUR_OF_DAY);
        selectedMinute = initial.get(Calendar.MINUTE);
        timeConfirmed = BookingAppointmentDateTime.parse(original) != null;
        if (BookingAppointmentDateTime.isValidPair(original, originalHospital)) {
            Calendar hospital = BookingAppointmentDateTime.parse(originalHospital);
            hospitalMinutes = hospital.get(Calendar.HOUR_OF_DAY) * 60 + hospital.get(Calendar.MINUTE);
        }
        if (savedInstanceState != null) {
            hospitalMinutes = savedInstanceState.getInt("hospitalMinutes", hospitalMinutes);
            selectedDate.setTimeInMillis(savedInstanceState.getLong("date", initial.getTimeInMillis()));
            displayedMonth.setTimeInMillis(savedInstanceState.getLong("month", initial.getTimeInMillis()));
            selectedHour = savedInstanceState.getInt("hour", selectedHour);
            selectedMinute = savedInstanceState.getInt("minute", selectedMinute);
            timeConfirmed = savedInstanceState.getBoolean("confirmed", timeConfirmed);
        }
        displayedMonth.set(Calendar.DAY_OF_MONTH, 1);
        calendar = new BookingScheduleCalendarBinder(root.findViewById(R.id.gridBookingAppointmentCalendar));
        root.findViewById(R.id.buttonBookingAppointmentBack).setOnClickListener(v -> listener.close());
        root.findViewById(R.id.buttonBookingAppointmentPreviousMonth).setOnClickListener(v -> changeMonth(-1));
        root.findViewById(R.id.buttonBookingAppointmentNextMonth).setOnClickListener(v -> changeMonth(1));
        root.findViewById(R.id.buttonBookingAppointmentCustomTime).setOnClickListener(v -> openTimeSheet(false));
        root.findViewById(R.id.layoutBookingHospitalTime).setOnClickListener(v -> openTimeSheet(true));
        root.findViewById(R.id.buttonBookingAppointmentComplete).setOnClickListener(v -> {
            if (!hasValidHospitalTime()) return;
            listener.onSchedule(BookingAppointmentDateTime.format(selectedDate, selectedHour, selectedMinute),
                    BookingAppointmentDateTime.format(selectedDate, hospitalMinutes / 60, hospitalMinutes % 60));
        });
        render();
    }

    void selectTime(boolean hospital, int hour, int minute) {
        if (hospital) {
            hospitalMinutes = hour * 60 + minute;
        } else {
            selectedHour = hour;
            selectedMinute = minute;
            timeConfirmed = true;
            if (!hasValidHospitalTime()) openTimeSheet(true);
        }
        render();
    }

    void save(Bundle outState) {
        outState.putLong("date", selectedDate.getTimeInMillis());
        outState.putLong("month", displayedMonth.getTimeInMillis());
        outState.putInt("hour", selectedHour);
        outState.putInt("minute", selectedMinute);
        outState.putBoolean("confirmed", timeConfirmed);
        outState.putInt("hospitalMinutes", hospitalMinutes);
    }

    private int meetingMinutes() { return selectedHour * 60 + selectedMinute; }

    private boolean hasValidHospitalTime() {
        return timeConfirmed && hospitalMinutes >= meetingMinutes();
    }

    private void openTimeSheet(boolean hospital) {
        int value = hospital && hospitalMinutes >= 0 ? hospitalMinutes : meetingMinutes();
        listener.openWheel(value / 60, value % 60, hospital ? meetingMinutes() : -1);
    }

    private void changeMonth(int offset) {
        displayedMonth.add(Calendar.MONTH, offset);
        render();
    }

    private void render() {
        ((TextView) root.findViewById(R.id.textBookingAppointmentDisplayedMonth)).setText(root.getContext().getString(
                R.string.final_schedule_month, displayedMonth.get(Calendar.YEAR), displayedMonth.get(Calendar.MONTH) + 1));
        Calendar today = BookingAppointmentDateTime.newCalendar();
        int current = today.get(Calendar.YEAR) * 12 + today.get(Calendar.MONTH);
        int shown = displayedMonth.get(Calendar.YEAR) * 12 + displayedMonth.get(Calendar.MONTH);
        View previous = root.findViewById(R.id.buttonBookingAppointmentPreviousMonth);
        previous.setEnabled(shown > current);
        previous.setAlpha(shown > current ? 1f : 0.3f);
        calendar.render(displayedMonth, selectedDate, System.currentTimeMillis(), date -> {
            selectedDate = (Calendar) date.clone();
            render();
        });
        String time = BookingTimeSheet.formatTime(root.getContext(), selectedHour, selectedMinute);
        ((TextView) root.findViewById(R.id.buttonBookingAppointmentCustomTime)).setText(
                timeConfirmed ? time : root.getContext().getString(R.string.final_schedule_time_select));
        root.findViewById(R.id.layoutBookingHospitalTime).setVisibility(timeConfirmed ? View.VISIBLE : View.GONE);
        TextView hospital = root.findViewById(R.id.textBookingHospitalTime);
        hospital.setTextColor(ContextCompat.getColor(root.getContext(), hasValidHospitalTime()
                ? R.color.final_text_accent_accessible : R.color.final_text_error));
        if (hospitalMinutes < 0) {
            hospital.setText(R.string.final_schedule_hospital_required);
        } else {
            int hour = hospitalMinutes / 60;
            String label = root.getContext().getString(R.string.final_schedule_hospital_value,
                    root.getContext().getString(hour < 12 ? R.string.final_schedule_am : R.string.final_schedule_pm),
                    hour % 12 == 0 ? 12 : hour % 12, hospitalMinutes % 60);
            hospital.setText(hasValidHospitalTime() ? label : label + "\n" + root.getContext().getString(R.string.final_schedule_hospital_early));
        }
        root.findViewById(R.id.layoutBookingAppointmentBottomAction).setVisibility(timeConfirmed ? View.VISIBLE : View.GONE);
        root.findViewById(R.id.buttonBookingAppointmentComplete).setEnabled(hasValidHospitalTime());
        SimpleDateFormat dateLabel = new SimpleDateFormat("yyyy년 M월 d일(E)", Locale.KOREA);
        dateLabel.setTimeZone(selectedDate.getTimeZone());
        ((TextView) root.findViewById(R.id.buttonBookingAppointmentComplete)).setText(
                root.getContext().getString(R.string.final_schedule_done, dateLabel.format(selectedDate.getTime()), time));
    }
}
