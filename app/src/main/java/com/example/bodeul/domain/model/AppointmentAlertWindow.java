package com.example.bodeul.domain.model;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 최신 상태만 잠금 화면 알림으로 쓴다. 과거 매칭·취소된 예약은 동행 알림을 예약하지 않는다. */
public final class AppointmentAlertWindow {
    private static final long INITIAL = 5 * 60_000L;
    private static final long MAX_GAP = 20 * 60_000L;
    private AppointmentAlertWindow() {}

    public record Plan(boolean match, boolean reminder, boolean progress, long nextCheckAt) {}

    public static Plan plan(List<AppointmentNotice> newestFirst, long lastCheck, long now) {
        long since = lastCheck <= 0 || lastCheck > now ? now - INITIAL : Math.max(lastCheck, now - MAX_GAP);
        boolean match = false, reminder = false, progress = false;
        long next = Long.MAX_VALUE;
        Set<String> processed = new HashSet<>();
        for (AppointmentNotice item : newestFirst) {
            if (item.kind() == AppointmentNotice.Kind.MATCH_HISTORY || !processed.add(item.appointmentId())) continue;
            long happened = item.occurredAtMillis();
            boolean fresh = happened > since && happened <= now;
            switch (item.kind()) {
                case MATCHED -> {
                    long meeting = item.appointmentAtMillis();
                    if (meeting > now) {
                        next = Math.min(next, meeting);
                        match |= fresh;
                    } else if (meeting > since && meeting > now - INITIAL) {
                        reminder = true;
                    }
                }
                case PREVIEW_DEPOSIT_DUE -> {
                    if (item.deadlineMillis() > now) {
                        match |= fresh;
                        next = Math.min(next, item.deadlineMillis());
                    }
                }
                case RELEASED, CANCELED, PREVIEW_DEPOSIT_EXPIRED, PREVIEW_MATCH_EXPIRED -> match |= fresh;
                case STARTED, CARE_ENDED, COMPLETED, PREVIEW_SETTLED -> progress |= fresh;
                default -> { }
            }
        }
        return new Plan(match, reminder, progress, next);
    }
}
