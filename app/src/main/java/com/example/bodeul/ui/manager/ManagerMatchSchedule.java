package com.example.bodeul.ui.manager;

import com.example.bodeul.domain.model.ManagerMatchOffer;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.TreeSet;

/** 기기 시간대와 무관하게 서버에서 받은 한국 시각의 만남 일시로만 검색한다. */
final class ManagerMatchSchedule {
    private static final TimeZone SEOUL = TimeZone.getTimeZone("Asia/Seoul");
    final List<ManagerMatchOffer> offers;
    private final Map<String, Integer> counts = new HashMap<>();

    ManagerMatchSchedule(List<ManagerMatchOffer> offers) {
        this.offers = Collections.unmodifiableList(new ArrayList<>(offers));
        for (ManagerMatchOffer offer : offers) {
            String day = offer.getMeetingAt().substring(0, 10);
            counts.put(day, count(day) + 1);
        }
    }

    int count(String day) {
        return counts.getOrDefault(day, 0);
    }

    List<ManagerMatchOffer> select(String day, String time) {
        List<ManagerMatchOffer> result = new ArrayList<>();
        for (ManagerMatchOffer offer : offers) {
            String meeting = offer.getMeetingAt();
            if ((day == null || meeting.startsWith(day)) && (time == null || meeting.endsWith(time))) {
                result.add(offer);
            }
        }
        return result;
    }

    String[] minuteOptions(String previous) {
        TreeSet<String> values = new TreeSet<>();
        for (int i = 0; i < 60; i += 5) values.add(two(i));
        for (ManagerMatchOffer offer : offers) values.add(offer.getMeetingAt().substring(14));
        if (previous != null) values.add(previous.substring(3));
        return values.toArray(new String[0]);
    }

    static String two(int value) {
        return String.format(Locale.ROOT, "%02d", value);
    }

    static String clock(int period, int hour, String minute) {
        return two((hour % 12) + period * 12) + ":" + minute;
    }

    static Calendar month(String selected) {
        Calendar value = Calendar.getInstance(SEOUL, Locale.KOREA);
        value.set(Calendar.DAY_OF_MONTH, 1);
        if (selected != null) value.set(Integer.parseInt(selected.substring(0, 4)),
                Integer.parseInt(selected.substring(5, 7)) - 1, 1);
        return value;
    }

    static String day(Calendar calendar) {
        return format(calendar.getTime(), "yyyy-MM-dd");
    }

    static String format(Date value, String pattern) {
        SimpleDateFormat fmt = new SimpleDateFormat(pattern, Locale.KOREA);
        fmt.setTimeZone(SEOUL);
        return fmt.format(value);
    }

    static String display(String value, String pattern) {
        if (value == null || value.isEmpty()) return "";
        SimpleDateFormat source = new SimpleDateFormat(value.length() == 10 ? "yyyy-MM-dd" : "yyyy-MM-dd HH:mm", Locale.ROOT);
        source.setTimeZone(SEOUL);
        source.setLenient(false);
        try {
            return format(source.parse(value), pattern);
        } catch (java.text.ParseException invalid) {
            return value;
        }
    }
}
