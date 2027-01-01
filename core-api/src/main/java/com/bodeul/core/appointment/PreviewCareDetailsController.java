package com.bodeul.core.appointment;

import java.net.URI;
import java.util.UUID;

import com.bodeul.core.appointment.PreviewCareDetailsService.Detail;
import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile(PreviewPaymentService.PROFILES)
@ConditionalOnProperty(name = {PreviewPaymentService.PROPERTY, PreviewCareDetailsService.PROPERTY}, havingValue = "true")
@RequestMapping("/api/appointments")
class PreviewCareDetailsController {
    private final PreviewCareDetailsService service;
    private final ObjectMapper mapper;

    PreviewCareDetailsController(PreviewCareDetailsService service, ObjectMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    @GetMapping(value = "/{appointmentId}", params = "includeCareDetails=true")
    ResponseEntity<Detail> get(@AuthenticationPrincipal AppUser user, @PathVariable UUID appointmentId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.get(user, appointmentId));
    }

    @PostMapping("/match-payment-preview/with-care-details")
    ResponseEntity<Detail> create(@AuthenticationPrincipal AppUser patient, @RequestBody ObjectNode body) {
        var details = PreviewCareDetails.parse(body.path("careDetails"));
        body.remove("careDetails");
        AppointmentController.CreateAppointmentRequest request;
        try {
            request = mapper.treeToValue(body, AppointmentController.CreateAppointmentRequest.class);
        } catch (JsonProcessingException invalid) {
            throw AppointmentException.invalidRequest("예약 요청 형식을 확인해 주세요.");
        }
        AppointmentController.requireHospitalTime(request.hospitalAppointmentAt());
        Detail created = service.create(patient, new AppointmentService.CreateAppointmentCommand(
                request.clientRequestId(), request.toDraft(), request.pricePolicyVersion(),
                request.confirmedFinalPrice(), true, details));
        return ResponseEntity.created(URI.create("/api/appointments/" + created.appointment().id()))
                .cacheControl(CacheControl.noStore()).body(created);
    }

    @PutMapping("/{appointmentId}/care-details")
    ResponseEntity<Detail> update(@AuthenticationPrincipal AppUser patient, @PathVariable UUID appointmentId,
                                  @RequestBody ObjectNode body) {
        var details = PreviewCareDetails.parse(body.path("careDetails"));
        body.remove("careDetails");
        var updated = service.update(patient, appointmentId, AppointmentController.parseInstructions(body), details);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(updated);
    }
}
