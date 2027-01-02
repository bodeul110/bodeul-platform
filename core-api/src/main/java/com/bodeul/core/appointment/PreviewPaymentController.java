package com.bodeul.core.appointment;

import java.net.URI;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile(PreviewPaymentService.PROFILES)
@ConditionalOnProperty(name = PreviewPaymentService.PROPERTY, havingValue = "true")
@RequestMapping("/api/appointments/match-payment-preview")
class PreviewPaymentController {
    private final PreviewPaymentService payments;

    private final ApplicationEventPublisher events;

    PreviewPaymentController(PreviewPaymentService payments, ApplicationEventPublisher events) {
        this.payments = payments;
        this.events = events;
    }

    @PostMapping
    ResponseEntity<AppointmentService.AppointmentView> create(@AuthenticationPrincipal AppUser patient,
            @RequestBody AppointmentController.CreateAppointmentRequest request) {
        AppointmentController.requireHospitalTime(request.hospitalAppointmentAt());
        var created = payments.create(patient, new AppointmentService.CreateAppointmentCommand(
                request.clientRequestId(), request.toDraft(), request.pricePolicyVersion(),
                request.confirmedFinalPrice(), true));
        return ResponseEntity.created(URI.create("/api/appointments/" + created.id()))
                .cacheControl(CacheControl.noStore()).body(created);
    }

    @PostMapping("/{appointmentId}/deposit")
    ResponseEntity<DepositReceipt> confirm(@AuthenticationPrincipal AppUser patient, @PathVariable UUID appointmentId,
            @RequestBody JsonNode request) {
        JsonNode version = request.path("version");
        JsonNode amount = request.path("expectedFinalPrice");
        if (!request.isObject() || request.size() != 2
                || !version.isIntegralNumber() || !version.canConvertToLong() || version.longValue() < 0
                || !amount.isIntegralNumber() || !amount.canConvertToInt() || amount.intValue() < 0) {
            throw AppointmentException.invalidRequest("확인한 예약 버전과 금액만 보내 주세요.");
        }
        payments.confirm(patient, appointmentId, version.longValue(), amount.intValue());
        events.publishEvent(new AppointmentInboxRefresh(appointmentId, false));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new DepositReceipt(appointmentId));
    }

    record DepositReceipt(UUID appointmentId) {}
}
