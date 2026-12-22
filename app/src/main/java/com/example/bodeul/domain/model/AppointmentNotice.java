package com.example.bodeul.domain.model;

public record AppointmentNotice(String appointmentId, Kind kind, long appointmentAtMillis,
                                long occurredAtMillis, long deadlineMillis) {
    public enum Kind {
        MATCHED, PREVIEW_DEPOSIT_DUE, CANCELED, STARTED, CARE_ENDED, COMPLETED
    }

    public boolean visibleTo(UserRole role, long nowMillis, boolean previewEnabled) {
        if (role != UserRole.PATIENT && role != UserRole.GUARDIAN && role != UserRole.MANAGER) {
            return false;
        }
        return kind != Kind.PREVIEW_DEPOSIT_DUE
                || (previewEnabled && role == UserRole.PATIENT && deadlineMillis > nowMillis);
    }
}
