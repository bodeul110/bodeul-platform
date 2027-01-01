package com.example.bodeul.domain.model;

import java.util.List;

/** 한 번의 홈 조회에서 같은 종류의 여러 알림은 하나로 묶고 이력이나 종료 알림은 다시 보내지 않는다. */
public final class AppointmentAlertWindow {
    private static final long WINDOW_MILLIS = 5 * 60_000L;
    private String account = "";
    private long lastMatch;
    private long lastReminder;

    public record Alerts(boolean match, boolean reminder) {}

    public Alerts take(String uid, List<AppointmentNotice> notices, long now) {
        if (!account.equals(uid)) {
            account = uid;
            lastMatch = lastReminder = 0;
        }
        boolean match = false;
        boolean reminder = false;
        for (AppointmentNotice item : notices) {
            if (item.kind() != AppointmentNotice.Kind.MATCHED || item.occurredAtMillis() > now) continue;
            long event = item.occurredAtMillis();
            long due = item.appointmentAtMillis();
            if (due <= now) {
                if (due > lastReminder && due > now - WINDOW_MILLIS) {
                    lastReminder = due;
                    reminder = true;
                }
            } else if (event > lastMatch && event > now - WINDOW_MILLIS) {
                lastMatch = event;
                match = true;
            }
        }
        return new Alerts(match, reminder);
    }
}
