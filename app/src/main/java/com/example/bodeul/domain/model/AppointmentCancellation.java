package com.example.bodeul.domain.model;

/** 서버가 현재 열람자에게 공개한 취소 내역. 상대방의 자유 입력 사유는 생략될 수 있다. */
public record AppointmentCancellation(UserRole actorRole, String reasonCode, String memo, String canceledAt) {
    public static boolean knownReason(String code) {
        return "PERSONAL".equals(code) || "HEALTH".equals(code) || "TRANSPORT".equals(code) || "OTHER".equals(code);
    }

    @Override public String toString() { return "AppointmentCancellation[비공개]"; }
}
