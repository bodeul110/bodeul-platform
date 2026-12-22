package com.bodeul.core.appointment;

import java.util.UUID;

import com.bodeul.core.auth.AppUserRepository;
import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile(PreviewPaymentService.PROFILES)
@ConditionalOnProperty(name = PreviewPaymentService.PROPERTY, havingValue = "true")
class PreviewPaymentService {
    static final String PROFILES = "preview & !production & database";
    static final String PROPERTY = "bodeul.match-payment-preview.enabled";

    private final AppointmentService appointments;
    private final ManagerMatchRepository repository;
    private final ManagerMatchService matches;
    private final AppUserRepository users;

    PreviewPaymentService(AppointmentService appointments, ManagerMatchRepository repository,
            ManagerMatchService matches, AppUserRepository users) {
        this.appointments = appointments;
        this.repository = repository;
        this.matches = matches;
        this.users = users;
    }

    AppointmentService.AppointmentView create(AppUser patient, AppointmentService.CreateAppointmentCommand command) {
        requireAvailable(patient);
        return appointments.createAppointment(patient, command);
    }

    void confirm(AppUser patient, UUID appointment, long version, int amount) {
        requireAvailable(patient);
        UUID managerId = repository.previewManager(appointment, patient.id());
        // 입금 대기 중 매니저의 계정 정지나 재심사가 있었으면 세션을 만들지 않는다.
        matches.requireApprovedManager(users.findById(managerId).orElseThrow(AppointmentException::matchUnavailable));
        repository.confirmPreviewDeposit(appointment, patient.id(), managerId, version, amount);
    }

    private void requireAvailable(AppUser patient) {
        if (patient == null || patient.role() != AppUserRole.PATIENT) throw AppointmentException.permissionDenied();
        matches.requireEnabled();
        if (!repository.previewAvailable()) throw AppointmentException.matchingUnavailable();
    }
}
