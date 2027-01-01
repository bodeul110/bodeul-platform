package com.example.bodeul.domain.model;

public record AppointmentNotice(String appointmentId, Kind kind, long appointmentAtMillis,
                                long occurredAtMillis, long deadlineMillis) {
    public enum Kind {
        MATCHED, PREVIEW_DEPOSIT_DUE, CANCELED, STARTED, CARE_ENDED, COMPLETED,
        MATCH_HISTORY, RELEASED, PREVIEW_DEPOSIT_EXPIRED, PREVIEW_MATCH_EXPIRED, PREVIEW_SETTLED
    }

    public boolean visibleTo(UserRole role, long nowMillis, boolean previewEnabled) {
        if (role != UserRole.PATIENT && role != UserRole.GUARDIAN && role != UserRole.MANAGER) {
            return false;
        }
        return switch (kind) {
            case PREVIEW_DEPOSIT_DUE -> previewEnabled && role == UserRole.PATIENT && deadlineMillis > nowMillis;
            case PREVIEW_DEPOSIT_EXPIRED, PREVIEW_MATCH_EXPIRED -> previewEnabled && role == UserRole.PATIENT;
            case PREVIEW_SETTLED -> previewEnabled && role == UserRole.MANAGER;
            case RELEASED -> role == UserRole.PATIENT;
            default -> true;
        };
    }
}
