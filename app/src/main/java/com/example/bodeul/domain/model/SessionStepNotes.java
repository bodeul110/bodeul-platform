package com.example.bodeul.domain.model;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/** 서버에서 현재 계정에 허용한 단계 기록만 보관한다. */
public final class SessionStepNotes {
    public static final SessionStepNotes EMPTY = new SessionStepNotes(Collections.emptyMap(), null, "", 0);
    private final Map<String, String> notes;
    private final Long hospitalMinutes;
    private final String finalCondition;
    private final long receivedAt;

    public SessionStepNotes(Map<String, String> notes, Long hospitalMinutes, String finalCondition, long receivedAt) {
        this.receivedAt = receivedAt;
        this.notes = Collections.unmodifiableMap(new HashMap<>(notes));
        this.hospitalMinutes = hospitalMinutes != null && hospitalMinutes >= 0 ? hospitalMinutes : null;
        this.finalCondition = finalCondition == null ? "" : finalCondition;
    }

    public String get(String code) {
        String value = notes.get(code);
        return value == null ? "" : value;
    }

    public Long getHospitalMinutes() { return hospitalMinutes; }
    public long getReceivedAtMillis() { return receivedAt; }

    public String getFinalCondition() { return finalCondition; }
}
