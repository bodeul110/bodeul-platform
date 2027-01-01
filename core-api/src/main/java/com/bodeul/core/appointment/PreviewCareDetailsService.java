package com.bodeul.core.appointment;

import java.util.UUID;

import com.bodeul.core.appointment.AppointmentService.AppointmentView;
import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile(PreviewPaymentService.PROFILES)
@ConditionalOnProperty(name = {PreviewPaymentService.PROPERTY, PreviewCareDetailsService.PROPERTY}, havingValue = "true")
class PreviewCareDetailsService {
    static final String PROPERTY = "bodeul.care-details-preview.enabled";

    record Detail(@JsonUnwrapped AppointmentView appointment,
                  @JsonInclude(JsonInclude.Include.NON_NULL) PreviewCareDetails careDetails) {}

    private final AppointmentService appointments;
    private final PreviewPaymentService payments;
    private final ManagerMatchService managers;
    private final ManagerMatchRepository matches;
    private final PreviewCareDetailsRepository care;

    PreviewCareDetailsService(AppointmentService appointments, PreviewPaymentService payments,
            ManagerMatchService managers, ManagerMatchRepository matches, PreviewCareDetailsRepository care) {
        this.appointments = appointments;
        this.payments = payments;
        this.managers = managers;
        this.matches = matches;
        this.care = care;
    }

    @Transactional
    public Detail create(AppUser patient, AppointmentService.CreateAppointmentCommand command) {
        requireAvailable(patient);
        AppointmentView appointment = appointments.createAppointment(patient, command);
        // 재시도 응답에는 최초 입력값이 아닌 현재 저장된 내용을 담는다.
        return new Detail(appointment, care.read(appointment, patient.id())
                .orElseThrow(AppointmentException::stateConflict));
    }

    @Transactional
    public Detail update(AppUser patient, UUID appointmentId, AppointmentService.UpdateInstructionsCommand command,
                         PreviewCareDetails details) {
        requireAvailable(patient);
        AppointmentView updated = appointments.updateInstructions(patient, appointmentId, command);
        // 부가 정보가 없거나 신체 정보가 바뀐 경우 전달사항과 버전 증가도 함께 롤백한다.
        care.update(updated, patient.id(), details);
        return new Detail(updated, details);
    }

    Detail get(AppUser user, UUID appointmentId) {
        AppointmentView view = appointments.getAppointment(user, appointmentId);
        if (view.paymentStatusCode() == null || !view.paymentStatusCode().startsWith("PREVIEW_")
                || !matches.previewAvailable() || !care.available() || !canRead(user, view)) {
            return new Detail(view, null);
        }
        return new Detail(view, care.read(view, user.id()).orElse(null));
    }

    private boolean canRead(AppUser user, AppointmentView view) {
        try {
            managers.requireEnabled();
            if (user.role() == AppUserRole.PATIENT) return user.id().equals(view.patientUserId());
            if (user.role() != AppUserRole.MANAGER || !user.id().equals(view.managerUserId())
                    || !("MATCHED".equals(view.status()) || "IN_PROGRESS".equals(view.status()))) return false;
            managers.requireApprovedManager(user);
            return true;
        } catch (AppointmentException unavailable) {
            // 심사 재확인에 실패해도 기존 예약 상세는 열고 추가 정보만 제외한다.
            return false;
        }
    }

    private void requireAvailable(AppUser patient) {
        payments.requireAvailable(patient);
        if (!care.available()) throw AppointmentException.matchingUnavailable();
    }
}
