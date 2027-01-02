package com.bodeul.core.appointment;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/appointments")
@Profile({"database", "appointment-test"})
class AppointmentController {

    private final AppointmentService appointmentService;

    private final ApplicationEventPublisher events;

    AppointmentController(AppointmentService appointmentService, ApplicationEventPublisher events) {
        this.appointmentService = appointmentService;
        this.events = events;
    }

    @GetMapping
    ResponseEntity<AppointmentsResponse> getMyAppointments(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new AppointmentsResponse(appointmentService.getMyAppointments(appUser)));
    }

    @GetMapping("/{appointmentId}")
    ResponseEntity<AppointmentService.AppointmentView> getAppointment(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser,
            @PathVariable UUID appointmentId) {
        return noStore(appointmentService.getAppointment(appUser, appointmentId));
    }

    // 구형 서버가 두 번째 시각을 무시한 채 접수하지 않도록 새 앱은 별도 경로를 사용한다.
    @PostMapping("/price-confirmed/with-hospital-time")
    ResponseEntity<AppointmentService.AppointmentView> createScheduled(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser,
            @RequestBody CreateAppointmentRequest request) {
        requireHospitalTime(request.hospitalAppointmentAt());
        return createAppointment(appUser, request);
    }

    static void requireHospitalTime(String value) {
        if (value == null || value.isBlank()) throw AppointmentException.invalidRequest("병원 예약 시간이 필요합니다.");
    }

    @PostMapping({"", "/price-confirmed"})
    ResponseEntity<AppointmentService.AppointmentView> createAppointment(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser,
            @RequestBody CreateAppointmentRequest request) {
        AppointmentService.AppointmentView created = appointmentService.createAppointment(
                appUser,
                new AppointmentService.CreateAppointmentCommand(
                        request == null ? null : request.clientRequestId(),
                        request == null ? null : request.toDraft(),
                        request == null ? null : request.pricePolicyVersion(),
                        request == null ? null : request.confirmedFinalPrice()));
        return ResponseEntity.created(URI.create("/api/appointments/" + created.id()))
                .cacheControl(CacheControl.noStore())
                .body(created);
    }

    @PutMapping("/{appointmentId}/with-hospital-time")
    ResponseEntity<AppointmentService.AppointmentView> updateScheduled(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser,
            @PathVariable UUID appointmentId,
            @RequestBody UpdateAppointmentRequest request) {
        requireHospitalTime(request.hospitalAppointmentAt());
        return updateAppointment(appUser, appointmentId, request);
    }

    @PutMapping("/{appointmentId}")
    ResponseEntity<AppointmentService.AppointmentView> updateAppointment(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser,
            @PathVariable UUID appointmentId,
            @RequestBody UpdateAppointmentRequest request) {
        return noStore(appointmentService.updateAppointment(
                appUser,
                appointmentId,
                new AppointmentService.UpdateAppointmentCommand(
                        request == null || request.version() == null ? -1 : request.version(),
                        request == null ? null : request.toDraft())));
    }

    @PutMapping("/{appointmentId}/instructions")
    ResponseEntity<AppointmentService.AppointmentView> updateInstructions(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser,
            @PathVariable UUID appointmentId,
            @RequestBody JsonNode body) {
        return noStore(appointmentService.updateInstructions(appUser, appointmentId, parseInstructions(body)));
    }

    static AppointmentService.UpdateInstructionsCommand parseInstructions(JsonNode body) {
        JsonNode version = body.path("version");
        if (!body.isObject() || body.size() != 4 || !version.isIntegralNumber() || !version.canConvertToLong()
                || !body.path("patientConditionSummary").isTextual() || !body.path("medicationSummary").isTextual()
                || !body.path("specialNotes").isTextual()) {
            throw AppointmentException.invalidRequest("전달사항과 예약 버전을 확인해 주세요.");
        }
        return new AppointmentService.UpdateInstructionsCommand(version.longValue(),
                body.get("patientConditionSummary").textValue(), body.get("medicationSummary").textValue(),
                body.get("specialNotes").textValue());
    }

    // 구버전 서버에서 사유가 조용히 무시되지 않도록 취소 경로를 구분한다.
    @PostMapping("/{appointmentId}/cancel-with-reason")
    ResponseEntity<AppointmentService.AppointmentView> cancelWithReason(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser,
            @PathVariable UUID appointmentId, @RequestBody JsonNode body) {
        var canceled = appointmentService.cancelWithReason(appUser, appointmentId, CancellationRequest.parse(body));
        events.publishEvent(new AppointmentInboxRefresh(appointmentId, false));
        return noStore(canceled);
    }

    @PostMapping("/{appointmentId}/cancel")
    ResponseEntity<AppointmentService.AppointmentView> cancelAppointment(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser,
            @PathVariable UUID appointmentId,
            @RequestBody CancelAppointmentRequest request) {
        long version = request == null || request.version() == null ? -1 : request.version();
        var canceled = appointmentService.cancelAppointment(appUser, appointmentId, version);
        events.publishEvent(new AppointmentInboxRefresh(appointmentId, false));
        return noStore(canceled);
    }

    @GetMapping("/{appointmentId}/follow-up")
    ResponseEntity<AppointmentService.AppointmentFollowUpView> getAppointmentFollowUp(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser,
            @PathVariable UUID appointmentId) {
        return noStore(appointmentService.getAppointmentFollowUp(appUser, appointmentId));
    }

    @PutMapping("/{appointmentId}/follow-up/stars")
    ResponseEntity<AppointmentService.AppointmentFollowUpView> saveReviewStars(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser,
            @PathVariable UUID appointmentId,
            @RequestBody ReviewStarsRequest request) {
        return noStore(appointmentService.updateAppointmentFollowUp(
                appUser, appointmentId, request.toCommand()));
    }

    @PatchMapping("/{appointmentId}/follow-up")
    ResponseEntity<AppointmentService.AppointmentFollowUpView> updateAppointmentFollowUp(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser,
            @PathVariable UUID appointmentId,
            @RequestBody UpdateAppointmentFollowUpRequest request) {
        return noStore(appointmentService.updateAppointmentFollowUp(
                appUser,
                appointmentId,
                request == null ? null : request.toCommand()));
    }

    private <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    record AppointmentsResponse(List<AppointmentService.AppointmentView> appointments) {
    }

    record CancelAppointmentRequest(Long version) {
    }

    record CreateAppointmentRequest(
            UUID clientRequestId,
            String pricePolicyVersion,
            JsonNode expectedFinalPrice,
            String linkedParticipantName,
            String linkedParticipantPhone,
            String linkedParticipantEmail,
            String patientConditionSummary,
            String medicationSummary,
            String hospitalName,
            String departmentName,
            double hospitalLatitude,
            double hospitalLongitude,
            String appointmentAt,
            String hospitalAppointmentAt,
            String meetingPlace,
            String specialNotes,
            String mobilitySupportCode,
            String tripTypeCode,
            String managerGenderPreferenceCode,
            String paymentMethodCode,
            String couponCode) {

        Integer confirmedFinalPrice() {
            if (expectedFinalPrice == null || expectedFinalPrice.isNull()) {
                return null;
            }
            if (!expectedFinalPrice.isIntegralNumber() || !expectedFinalPrice.canConvertToInt()) {
                throw AppointmentException.invalidRequest("확인한 예약 금액은 정수로 보내 주세요.");
            }
            return expectedFinalPrice.intValue();
        }

        AppointmentService.AppointmentDraft toDraft() {
            return new AppointmentService.AppointmentDraft(
                    linkedParticipantName,
                    linkedParticipantPhone,
                    linkedParticipantEmail,
                    patientConditionSummary,
                    medicationSummary,
                    hospitalName,
                    departmentName,
                    hospitalLatitude,
                    hospitalLongitude,
                    appointmentAt,
                    hospitalAppointmentAt,
                    meetingPlace,
                    specialNotes,
                    mobilitySupportCode,
                    tripTypeCode,
                    managerGenderPreferenceCode,
                    paymentMethodCode,
                    couponCode);
        }
    }

    record UpdateAppointmentRequest(
            Long version,
            String linkedParticipantName,
            String linkedParticipantPhone,
            String linkedParticipantEmail,
            String patientConditionSummary,
            String medicationSummary,
            String hospitalName,
            String departmentName,
            double hospitalLatitude,
            double hospitalLongitude,
            String appointmentAt,
            String hospitalAppointmentAt,
            String meetingPlace,
            String specialNotes,
            String mobilitySupportCode,
            String tripTypeCode,
            String managerGenderPreferenceCode,
            String paymentMethodCode,
            String couponCode) {

        AppointmentService.AppointmentDraft toDraft() {
            return new AppointmentService.AppointmentDraft(
                    linkedParticipantName,
                    linkedParticipantPhone,
                    linkedParticipantEmail,
                    patientConditionSummary,
                    medicationSummary,
                    hospitalName,
                    departmentName,
                    hospitalLatitude,
                    hospitalLongitude,
                    appointmentAt,
                    hospitalAppointmentAt,
                    meetingPlace,
                    specialNotes,
                    mobilitySupportCode,
                    tripTypeCode,
                    managerGenderPreferenceCode,
                    paymentMethodCode,
                    couponCode);
        }
    }

    record ReviewStarsRequest(JsonNode version, JsonNode kindness, JsonNode professionalism, JsonNode communication) {
        AppointmentService.UpdateAppointmentFollowUpCommand toCommand() {
            if (version == null || !version.isIntegralNumber() || !version.canConvertToLong()) {
                throw AppointmentException.invalidRequest("후속 기록 버전이 필요합니다.");
            }
            var stars = new AppointmentService.ReviewStars(
                    score(kindness), score(professionalism), score(communication));
            return new AppointmentService.UpdateAppointmentFollowUpCommand(
                    version.longValue(), null, null, null, null, stars);
        }

        private int score(JsonNode value) {
            if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()) {
                throw AppointmentException.invalidRequest("세 항목의 별점을 모두 선택해 주세요.");
            }
            return value.intValue();
        }
    }

    record UpdateAppointmentFollowUpRequest(
            Long version,
            String reviewRatingCode,
            String settlementFollowUpStatus,
            String settlementFollowUpNote,
            String supportEscalationStatus) {

        AppointmentService.UpdateAppointmentFollowUpCommand toCommand() {
            return new AppointmentService.UpdateAppointmentFollowUpCommand(
                    version == null ? -1 : version,
                    reviewRatingCode,
                    settlementFollowUpStatus,
                    settlementFollowUpNote,
                    supportEscalationStatus,
                    null);
        }
    }
}
