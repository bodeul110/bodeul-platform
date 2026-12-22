package com.example.bodeul.domain.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 배정 목록에서 사용할 수 있는 동작만 보관하고, 세션 원문과 메모는 보관하지 않는다. */
public final class ManagerSchedule {
    public enum Action {
        NONE, START, RESUME, JOURNAL, REPORT_RETRY;

        public boolean allowsChat() {
            return this == START || this == RESUME;
        }

        public static Action resolve(AppointmentStatus booking, SessionStatus session,
                boolean careEnded, boolean retryReport) {
            if (booking == null || session == null || booking == AppointmentStatus.CANCELED
                    || booking == AppointmentStatus.REQUESTED || session == SessionStatus.CANCELED) return NONE;
            if (session == SessionStatus.COMPLETED) return retryReport ? REPORT_RETRY : NONE;
            if (booking == AppointmentStatus.COMPLETED) return NONE;
            if (careEnded || session == SessionStatus.CARE_ENDED) return JOURNAL;
            return session == SessionStatus.READY ? START : RESUME;
        }
    }

    public final List<AppointmentRequest> appointments;
    public final boolean actionsUnavailable;
    private final Map<String, Action> actions;

    public ManagerSchedule(List<AppointmentRequest> rows, Map<String, Action> actions, boolean unavailable) {
        this.appointments = Collections.unmodifiableList(new ArrayList<>(rows));
        this.actions = new HashMap<>(actions);
        this.actionsUnavailable = unavailable;
    }

    public Action actionFor(String id) {
        return actions.getOrDefault(id, Action.NONE);
    }
}
