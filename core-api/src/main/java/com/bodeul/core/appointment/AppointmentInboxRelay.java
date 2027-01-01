package com.bodeul.core.appointment;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.consent.AdultPatientGuardianSharingPolicy.InformationScope;
import com.bodeul.core.consent.GuardianSharingConsentAccess;
import jakarta.annotation.PreDestroy;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/** 신호는 보조 수단이다. 발송 지연·실패가 확정된 예약 응답에 영향을 주지 않는다. */
@Component
@Profile("preview & database & !production")
@ConditionalOnProperty(name = "FIREBASE_PROJECT_ID", havingValue = "bodeul-dev")
class AppointmentInboxRelay {
    private final AppointmentRepository appointments;
    private final GuardianSharingConsentAccess consent;
    private final AppointmentInboxRefresh.Sender sender;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(0, 2, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(64), Thread.ofPlatform().name("appointment-hint-", 0).daemon().factory());

    AppointmentInboxRelay(AppointmentRepository appointments, GuardianSharingConsentAccess consent,
                          AppointmentInboxRefresh.Sender sender) {
        this.appointments = appointments;
        this.consent = consent;
        this.sender = sender;
    }

    @TransactionalEventListener(fallbackExecution = true)
    void afterCommit(AppointmentInboxRefresh event) {
        if (event.appointmentId() == null) return;
        try {
            worker.execute(() -> {
                try {
                    List<UUID> recipients = recipients(event);
                    if (!recipients.isEmpty()) sender.refreshInbox(recipients);
                } catch (RuntimeException unavailable) {
                    LoggerFactory.getLogger(getClass()).warn("예약 알림함 새로고침 신호 생략");
                }
            });
        } catch (RejectedExecutionException busy) {
            LoggerFactory.getLogger(getClass()).warn("예약 알림함 지연으로 정기 조회 전환");
        }
    }

    List<UUID> recipients(AppointmentInboxRefresh event) {
        var row = appointments.findById(event.appointmentId()).orElse(null);
        if (row == null || row.patientUserId() == null) return List.of();
        if (event.patientOnly() || "REQUESTED".equals(row.status())) return List.of(row.patientUserId());
        List<UUID> recipients = new ArrayList<>();
        recipients.add(row.patientUserId());
        if (row.managerUserId() != null) recipients.add(row.managerUserId());
        UUID guardian = row.guardianUserId();
        if (guardian != null && consent.isAllowed(new AppUser(guardian, "", AppUserRole.GUARDIAN),
                row.id(), row.patientUserId(), guardian, InformationScope.APPOINTMENT)) recipients.add(guardian);
        return List.copyOf(recipients);
    }

    @PreDestroy void stop() { worker.shutdownNow(); }
}
