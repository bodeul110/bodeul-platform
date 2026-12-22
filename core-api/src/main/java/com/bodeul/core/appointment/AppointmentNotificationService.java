package com.bodeul.core.appointment;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import com.bodeul.core.appointment.AppointmentNotificationSource.Facts;
import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.consent.AdultPatientGuardianSharingPolicy.InformationScope;
import com.bodeul.core.consent.GuardianSharingConsentAccess;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("database")
class AppointmentNotificationService {
    enum Kind { MATCHED, PREVIEW_DEPOSIT_DUE, CANCELED, STARTED, CARE_ENDED, COMPLETED }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Notice(UUID appointmentId, Kind kind, long appointmentAtMillis,
            long occurredAtMillis, Long deadlineMillis) {
    }

    private final AppointmentNotificationSource source;
    private final GuardianSharingConsentAccess consent;

    AppointmentNotificationService(AppointmentNotificationSource source, GuardianSharingConsentAccess consent) {
        this.source = source;
        this.consent = consent;
    }

    @Transactional(readOnly = true)
    public List<Notice> list(AppUser user) {
        if (user == null || user.id() == null || user.role() == null || user.role() == AppUserRole.ADMIN) {
            throw AppointmentException.readRoleNotSupported();
        }
        List<Notice> notices = new ArrayList<>();
        for (Facts row : source.findForInbox(user.id(), user.role())) {
            if (!canRead(user, row)) continue;
            append(notices, user.role(), row, Instant.now());
        }
        return notices.stream().sorted(Comparator.comparingLong(Notice::occurredAtMillis).reversed()
                .thenComparing(Notice::appointmentId)).limit(100).toList();
    }

    private boolean canRead(AppUser user, Facts row) {
        return switch (user.role()) {
            case PATIENT -> user.id().equals(row.patientId());
            case MANAGER -> user.id().equals(row.managerId());
            case GUARDIAN -> user.id().equals(row.guardianId()) && consent.isAllowed(user, row.id(),
                    row.patientId(), row.guardianId(), InformationScope.APPOINTMENT);
            default -> false;
        };
    }

    private static void append(List<Notice> out, AppUserRole role, Facts row, Instant now) {
        if ("REQUESTED".equals(row.status())) {
            if (role == AppUserRole.PATIENT && "PREVIEW_DEPOSIT_DUE".equals(row.paymentStatus())
                    && row.previewUntil() != null && row.previewUntil().isAfter(now) && row.updatedAt() != null) {
                out.add(new Notice(row.id(), Kind.PREVIEW_DEPOSIT_DUE, row.appointmentAt().toEpochMilli(),
                        row.updatedAt().toEpochMilli(), row.previewUntil().toEpochMilli()));
            }
            return;
        }
        // 취소 후에는 예전 매칭·입금 요청을 다시 안내하지 않는다.
        if ("CANCELED".equals(row.status())) {
            add(out, row, Kind.CANCELED, row.canceledAt() == null ? row.updatedAt() : row.canceledAt());
            return;
        }
        if (row.managerId() == null) return;
        if ("MATCHED".equals(row.status())) {
            add(out, row, Kind.MATCHED, row.matchedAt());
            return;
        }
        if ("COMPLETED".equals(row.status())) {
            add(out, row, Kind.COMPLETED, row.completedAt());
        } else if ("IN_PROGRESS".equals(row.status()) || "CARE_ENDED".equals(row.status())) {
            if (row.careEndedAt() != null) add(out, row, Kind.CARE_ENDED, row.careEndedAt());
            else add(out, row, Kind.STARTED, row.startedAt());
        }
    }

    private static void add(List<Notice> out, Facts row, Kind kind, Instant time) {
        if (time != null) {
            out.add(new Notice(row.id(), kind, row.appointmentAt().toEpochMilli(), time.toEpochMilli(), null));
        }
    }
}
