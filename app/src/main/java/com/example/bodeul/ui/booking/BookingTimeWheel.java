package com.example.bodeul.ui.booking;

import android.content.Context;
import android.os.Build;
import android.view.View;
import android.widget.NumberPicker;
import android.widget.TextView;
import androidx.core.content.ContextCompat;
import com.example.bodeul.R;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;

/** 일반 예약 시트와 보호자 보안 창에서 동일한 시간 휠을 사용한다. */
final class BookingTimeWheel {
    private final Context context;
    private final int meetingMinutes;
    private int hour;
    private int minute;

    BookingTimeWheel(View root, int currentHour, int currentMinute, int initialMinute, int meetingMinutes,
                     Runnable dismiss, BiConsumer<Integer, Integer> onConfirm) {
        this.context = root.getContext();
        this.meetingMinutes = meetingMinutes;
        hour = currentHour;
        minute = currentMinute;
        if (hospital()) {
            ((TextView) root.findViewById(R.id.textBookingTimeTitle)).setText(R.string.final_schedule_hospital_sheet_title);
            ((TextView) root.findViewById(R.id.textBookingTimeHint)).setText(R.string.final_schedule_hospital_hint);
        }
        NumberPicker periodPicker = root.findViewById(R.id.pickerBookingPeriod);
        NumberPicker hourPicker = root.findViewById(R.id.pickerBookingHour);
        NumberPicker minutePicker = root.findViewById(R.id.pickerBookingMinute);
        configure(periodPicker, 0, 1, hour / 12);
        periodPicker.setDisplayedValues(new String[]{context.getString(R.string.final_schedule_am), context.getString(R.string.final_schedule_pm)});
        configure(hourPicker, 1, 12, hour % 12 == 0 ? 12 : hour % 12);
        // 과거 예약의 임의 분과 만남 시각은 5분 간격에 맞지 않아도 그대로 고를 수 있다.
        List<Integer> minutes = minuteOptions(initialMinute, meetingMinutes);
        String[] labels = new String[minutes.size()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = String.format(Locale.KOREA, "%02d", minutes.get(i));
        }
        configure(minutePicker, 0, labels.length - 1, minutes.indexOf(minute));
        minutePicker.setDisplayedValues(labels);
        hourPicker.setFormatter(value -> String.format(Locale.KOREA, "%02d", value));
        NumberPicker.OnValueChangeListener change = (picker, oldValue, newValue) -> {
            hour = periodPicker.getValue() * 12 + hourPicker.getValue() % 12;
            minute = minutes.get(minutePicker.getValue());
            render(root);
        };
        periodPicker.setOnValueChangedListener(change);
        hourPicker.setOnValueChangedListener(change);
        minutePicker.setOnValueChangedListener(change);
        root.findViewById(R.id.buttonCloseBookingTime).setOnClickListener(v -> dismiss.run());
        root.findViewById(R.id.buttonConfirmBookingTime).setOnClickListener(v -> {
            if (tooEarly()) return;
            dismiss.run();
            onConfirm.accept(hour, minute);
        });
        render(root);
    }

    private void configure(NumberPicker picker, int min, int max, int value) {
        picker.setMinValue(min);
        picker.setMaxValue(max);
        picker.setValue(value);
        picker.setWrapSelectorWheel(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            picker.setTextSize(18 * context.getResources().getDisplayMetrics().scaledDensity);
            picker.setTextColor(ContextCompat.getColor(context, R.color.final_text_primary));
            picker.setSelectionDividerHeight(0);
        }
    }

    static List<Integer> minuteOptions(int initial, int meetingMinutes) {
        List<Integer> options = new ArrayList<>();
        for (int value = 0; value < 60; value++) {
            if (value % 5 == 0 || value == initial || value == meetingMinutes % 60) options.add(value);
        }
        return options;
    }

    private boolean hospital() { return meetingMinutes >= 0; }
    private boolean tooEarly() { return hospital() && hour * 60 + minute < meetingMinutes; }

    private void render(View root) {
        TextView confirm = root.findViewById(R.id.buttonConfirmBookingTime);
        confirm.setText(context.getString(hospital() ? R.string.final_schedule_hospital_done
                : R.string.final_schedule_time_done, BookingTimeSheet.formatTime(context, hour, minute)));
        confirm.setEnabled(!tooEarly());
        root.findViewById(R.id.textBookingTimeError).setVisibility(tooEarly() ? View.VISIBLE : View.INVISIBLE);
    }

    int hour() { return hour; }
    int minute() { return minute; }
}
