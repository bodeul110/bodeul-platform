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
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("database")
class AppointmentNotificationService {
    enum Kind {
        MATCHED, PREVIEW_DEPOSIT_DUE, CANCELED, STARTED, CARE_ENDED, COMPLETED,
        MATCH_HISTORY, RELEASED, PREVIEW_DEPOSIT_EXPIRED, PREVIEW_MATCH_EXPIRED, PREVIEW_SETTLED
    }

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

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Notice> list(AppUser user) {
        if (user == null || user.id() == null || user.role() == null || user.role() == AppUserRole.ADMIN) {
            throw AppointmentException.readRoleNotSupported();
        }
        List<Notice> notices = new ArrayList<>();
        Instant now = Instant.now();
        if (user.role() == AppUserRole.PATIENT) {
            for (var row : source.releasedForPatient(user.id())) {
                notices.add(new Notice(row.id(), Kind.MATCH_HISTORY, row.appointmentAt().toEpochMilli(),
                        row.matchedAt().toEpochMilli(), null));
                notices.add(new Notice(row.id(), Kind.RELEASED, row.appointmentAt().toEpochMilli(),
                        row.releasedAt().toEpochMilli(), null));
            }
        }
        for (Facts row : source.findForInbox(user.id(), user.role())) {
            if (!canRead(user, row)) continue;
            append(notices, user.role(), row, now);
        }
        return notices.stream().sorted(Comparator.comparingLong(Notice::occurredAtMillis).reversed()
                .thenComparing(Notice::appointmentId).thenComparing(notice -> notice.kind() == Kind.MATCH_HISTORY)).limit(100).toList();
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
            if (role != AppUserRole.PATIENT || row.previewUntil() == null) return;
            boolean deposit = "PREVIEW_DEPOSIT_DUE".equals(row.paymentStatus());
            if (!row.previewUntil().isAfter(now)) {
                if (deposit || "PREVIEW_MATCHING".equals(row.paymentStatus())) {
                    add(out, row, deposit ? Kind.PREVIEW_DEPOSIT_EXPIRED : Kind.PREVIEW_MATCH_EXPIRED, row.previewUntil());
                }
            } else if (deposit && row.updatedAt() != null) {
                out.add(new Notice(row.id(), Kind.PREVIEW_DEPOSIT_DUE, row.appointmentAt().toEpochMilli(),
                        row.updatedAt().toEpochMilli(), row.previewUntil().toEpochMilli()));
            }
            return;
        }
        if ("CANCELED".equals(row.status())) {
            if (row.canceledAt() != null) add(out, row, Kind.MATCH_HISTORY, row.matchedAt());
            add(out, row, Kind.CANCELED, row.canceledAt() == null ? row.updatedAt() : row.canceledAt());
            return;
        }
        if (row.managerId() == null) return;
        if ("MATCHED".equals(row.status())) {
            add(out, row, Kind.MATCHED, row.matchedAt());
            return;
        }
        boolean completed = "COMPLETED".equals(row.status());
        if (!completed && !"IN_PROGRESS".equals(row.status()) && !"CARE_ENDED".equals(row.status())) return;
        // 지난 매칭은 알림함에만 표시한다. 이전 앱이 동행 시각 알림을 예약하지 않도록 별도 종류를 쓴다.
        add(out, row, Kind.MATCH_HISTORY, row.matchedAt());
        add(out, row, Kind.STARTED, row.startedAt());
        add(out, row, Kind.CARE_ENDED, row.careEndedAt());
        if (completed) {
            boolean simulated = role == AppUserRole.MANAGER && ("PREVIEW_CARD_SIMULATED".equals(row.paymentStatus())
                    || "PREVIEW_DEPOSIT_SIMULATED".equals(row.paymentStatus()));
            add(out, row, simulated ? Kind.PREVIEW_SETTLED : Kind.COMPLETED, row.completedAt());
        }
    }

    private static void add(List<Notice> out, Facts row, Kind kind, Instant time) {
        if (time != null) {
            out.add(new Notice(row.id(), kind, row.appointmentAt().toEpochMilli(), time.toEpochMilli(), null));
        }
    }
}
