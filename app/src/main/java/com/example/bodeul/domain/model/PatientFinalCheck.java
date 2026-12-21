package com.example.bodeul.domain.model;

/** 세션별 서버 버전과 함께 다루는 최종 확인 입력. 일지 원문과는 분리한다. */
public final class PatientFinalCheck {
    public enum Action { LOAD, SAVE, COMPLETE }
    public final long revision;
    public final String condition;
    public final boolean belongings;
    public final boolean notifyGuardian;
    public final String guardianNote;
    public final boolean notificationAvailable;

    public PatientFinalCheck(long revision, String condition, boolean belongings, boolean notifyGuardian,
            String guardianNote, boolean notificationAvailable) {
        this.revision = revision;
        this.condition = condition;
        this.belongings = belongings;
        this.notifyGuardian = notifyGuardian;
        this.guardianNote = guardianNote;
        this.notificationAvailable = notificationAvailable;
    }

    public boolean ready() {
        return belongings && ("GOOD".equals(condition) || "NORMAL".equals(condition) || "TIRED".equals(condition));
    }
}
