package com.example.bodeul.ui.booking;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.example.bodeul.R;

/** 네이티브 시간 휠의 미확정 값을 복원하며 확인할 때만 예약 선택기에 전달한다. */
public final class BookingTimeSheet extends BookingSelectorSheet {
    static final int HEIGHT_DP = 464;
    static final String TAG = "bookingTime";
    static final String RESULT = "bookingTimeSelection";
    private int hour;
    private int minute;
    private BookingTimeWheel wheel;

    static BookingTimeSheet create(int hour, int minute, int meetingMinutes) {
        BookingTimeSheet sheet = new BookingTimeSheet();
        Bundle args = new Bundle();
        args.putInt("hour", hour);
        args.putInt("minute", minute);
        args.putInt("meetingMinutes", meetingMinutes);
        sheet.setArguments(args);
        return sheet;
    }

    static String formatTime(Context context, int hour, int minute) {
        return context.getString(R.string.final_schedule_time_value,
                context.getString(hour < 12 ? R.string.final_schedule_am : R.string.final_schedule_pm),
                hour % 12 == 0 ? 12 : hour % 12, minute);
    }

    @Override public void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        Bundle values = state == null ? requireArguments() : state;
        hour = values.getInt("hour");
        minute = values.getInt("minute");
    }

    @Override public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        return inflater.inflate(R.layout.sheet_booking_time, container, false);
    }

    @Override public void onViewCreated(@NonNull View root, @Nullable Bundle state) {
        int meeting = requireArguments().getInt("meetingMinutes", -1);
        wheel = new BookingTimeWheel(root, hour, minute, requireArguments().getInt("minute"), meeting,
                this::dismiss, (selectedHour, selectedMinute) -> {
                    Bundle result = new Bundle();
                    result.putBoolean("hospital", meeting >= 0);
                    result.putInt("hour", selectedHour);
                    result.putInt("minute", selectedMinute);
                    getParentFragmentManager().setFragmentResult(RESULT, result);
                });
    }

    @Override public void onDestroyView() {
        if (wheel != null) {
            hour = wheel.hour();
            minute = wheel.minute();
            wheel = null;
        }
        super.onDestroyView();
    }

    @Override public void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putInt("hour", wheel == null ? hour : wheel.hour());
        outState.putInt("minute", wheel == null ? minute : wheel.minute());
        super.onSaveInstanceState(outState);
    }

    @Override protected int preferredHeightDp() { return HEIGHT_DP; }
}
