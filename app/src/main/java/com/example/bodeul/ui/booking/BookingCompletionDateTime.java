package com.example.bodeul.ui.booking;

import android.content.Context;
import com.example.bodeul.R;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * API의 예약 일시 문자열을 완료 화면용 날짜와 시간으로 나눈다.
 */
final class BookingCompletionDateTime {
    private static final String API_PATTERN = "yyyy-MM-dd HH:mm";

    private BookingCompletionDateTime() {
    }

    static String schedule(Context context, String meeting, String hospital) {
        return hospital == null || hospital.isEmpty() ? meeting :
                context.getString(R.string.final_schedule_pair, meeting, format(hospital, Locale.KOREA).getTime());
    }

    static String compact(String appointmentAt) {
        if (appointmentAt == null || appointmentAt.isEmpty()) return "";
        SimpleDateFormat parser = new SimpleDateFormat(API_PATTERN, Locale.ROOT);
        parser.setLenient(false);
        ParsePosition position = new ParsePosition(0);
        Date parsed = parser.parse(appointmentAt, position);
        if (parsed == null || position.getIndex() != appointmentAt.length()) return "";
        return new SimpleDateFormat("MM.dd(E) a hh:mm", Locale.KOREA).format(parsed);
    }

    static DisplayValue format(String appointmentAt, Locale locale) {
        String normalized = appointmentAt == null ? "" : appointmentAt.trim();
        if (normalized.isEmpty()) {
            return new DisplayValue("", "");
        }

        SimpleDateFormat parser = new SimpleDateFormat(API_PATTERN, Locale.ROOT);
        parser.setLenient(false);
        ParsePosition position = new ParsePosition(0);
        Date parsed = parser.parse(normalized, position);
        if (parsed == null || position.getIndex() != normalized.length()) {
            // 예전 데이터 형식은 감추지 않고 원문을 날짜 위치에 그대로 보여준다.
            return new DisplayValue(normalized, "");
        }
        SimpleDateFormat dateFormatter = new SimpleDateFormat("yyyy. MM. dd (E)", locale);
        SimpleDateFormat timeFormatter = new SimpleDateFormat("a hh:mm", locale);
        return new DisplayValue(
                dateFormatter.format(parsed),
                timeFormatter.format(parsed)
        );
    }

    static final class DisplayValue {
        private final String date;
        private final String time;

        DisplayValue(String date, String time) {
            this.date = date;
            this.time = time;
        }

        String getDate() {
            return date;
        }

        String getTime() {
            return time;
        }
    }
}
