package com.bodeul.core.appointment;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRole;

interface AppointmentNotificationSource {

    List<Facts> findForInbox(UUID userId, AppUserRole role);

    record Facts(UUID id, UUID patientId, UUID guardianId, UUID managerId,
            Instant appointmentAt, String status, Instant updatedAt, String paymentStatus,
            Instant previewUntil, Instant matchedAt, Instant startedAt, Instant canceledAt,
            Instant careEndedAt, Instant completedAt) {
    }
}
