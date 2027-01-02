package com.bodeul.core.appointment;

import com.bodeul.core.appointment.PreviewQualificationService.Items;
import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/appointments/manager-matches/qualifications")
@Profile(PreviewPaymentService.PROFILES)
@ConditionalOnProperty(name = {PreviewPaymentService.PROPERTY, PreviewCareDetailsService.PROPERTY,
        "bodeul.manager-matching.enabled"}, havingValue = "true")
class PreviewQualificationController {
    private final PreviewQualificationService service;

    PreviewQualificationController(PreviewQualificationService service) {
        this.service = service;
    }

    @GetMapping
    ResponseEntity<Items> own(@AuthenticationPrincipal AppUser user, @RequestParam MultiValueMap<String, String> params) {
        if (!params.isEmpty()) throw invalid();
        return response(service.own(user));
    }

    @PostMapping
    ResponseEntity<Items> submit(@AuthenticationPrincipal AppUser user, @RequestParam MultiValueMap<String, String> params,
                                 @RequestBody JsonNode body) {
        if (!params.isEmpty() || body == null || !body.isObject()
                || body.size() != (body.has("publishOnApproval") ? 4 : 3)
                || (body.has("publishOnApproval") && !body.get("publishOnApproval").isBoolean())
                || !body.path("kind").isTextual() || !body.path("image").isTextual()
                || !body.path("version").isIntegralNumber() || !body.path("version").canConvertToLong()) {
            throw invalid();
        }
        return response(service.submit(user, body.get("kind").textValue(), body.get("version").longValue(),
                body.get("image").textValue(), body.path("publishOnApproval").booleanValue()));
    }

    private static AppointmentException invalid() {
        return AppointmentException.invalidRequest("선택 자격 항목과 현재 버전, 검수용 이미지만 보내 주세요.");
    }

    private static ResponseEntity<Items> response(Items items) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(items);
    }
}
