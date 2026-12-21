package com.bodeul.core.session;

import java.util.Set;

/** 기존 매니저 일지와 분리된 환자 최종 확인 원문이다. */
record PatientFinalCheck(String condition, boolean belongings, boolean notifyGuardian, String guardianNote) {
    static final PatientFinalCheck EMPTY = new PatientFinalCheck("", false, false, "");
    PatientFinalCheck {
        condition = condition == null ? "" : condition;
        guardianNote = guardianNote == null ? "" : guardianNote;
        if (!Set.of("", "GOOD", "NORMAL", "TIRED").contains(condition)
                || guardianNote.codePointCount(0, guardianNote.length()) > 500 || guardianNote.indexOf('\0') >= 0) {
            throw CompanionSessionException.invalidRequest("컨디션 또는 보호자 전달사항을 확인해 주세요.");
        }
    }
    boolean ready() { return !condition.isEmpty() && belongings; }

    record Stored(long revision, PatientFinalCheck form, boolean submitted) {}
    record View(long revision, PatientFinalCheck form, boolean notificationAvailable) {}
}
