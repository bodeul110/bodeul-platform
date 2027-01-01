package com.bodeul.core.appointment;

import java.util.Set;
import java.util.UUID;

import com.bodeul.core.appointment.PreviewManagerService.ManagerProfile;
import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/appointments")
@Profile(PreviewPaymentService.PROFILES)
@ConditionalOnProperty(name = {PreviewPaymentService.PROPERTY, PreviewCareDetailsService.PROPERTY}, havingValue = "true")
class PreviewManagerController {
    private final PreviewManagerService service;

    PreviewManagerController(PreviewManagerService service) {
        this.service = service;
    }

    @GetMapping("/manager-matches/filtered")
    ResponseEntity<ManagerMatchController.Offers> filtered(@AuthenticationPrincipal AppUser user,
            @RequestParam MultiValueMap<String, String> params) {
        String sex = params.getFirst("sex");
        String min = params.getFirst("minAge");
        String max = params.getFirst("maxAge");
        if (params.isEmpty() || !Set.of("sex", "minAge", "maxAge").containsAll(params.keySet())
                || params.values().stream().anyMatch(values -> values.size() != 1)
                || (sex != null && !Set.of("MALE", "FEMALE").contains(sex))
                || (min != null && !min.matches("[1-8]0")) || (max != null && !max.matches("[1-7]?9"))
                || (min != null && max != null && Integer.parseInt(min) > Integer.parseInt(max))) {
            throw AppointmentException.invalidRequest("성별과 연령대를 다시 선택해 주세요.");
        }
        return response(new ManagerMatchController.Offers(service.filtered(user, sex,
                min == null ? null : Integer.valueOf(min), max == null ? null : Integer.valueOf(max))));
    }

    @GetMapping("/manager-matches/profile")
    ResponseEntity<ManagerProfile> own(@AuthenticationPrincipal AppUser user) {
        return response(service.own(user));
    }

    @PostMapping("/manager-matches/profile")
    ResponseEntity<ManagerProfile> update(@AuthenticationPrincipal AppUser user, @RequestBody JsonNode body) {
        boolean photo = body != null && body.has("portrait");
        if (body == null || !body.isObject() || body.size() != (photo ? 3 : 2)
                || (photo && !body.get("portrait").isTextual()) || !body.path("introduction").isTextual()
                || !body.path("version").isIntegralNumber() || !body.path("version").canConvertToLong()
                || body.path("version").longValue() < 0) {
            throw AppointmentException.invalidRequest("소개와 사진, 현재 프로필 버전을 확인해 주세요.");
        }
        return response(service.update(user, body.get("version").longValue(), body.get("introduction").textValue(),
                photo ? body.get("portrait").textValue() : null));
    }

    @GetMapping("/{appointmentId}/manager-profile")
    ResponseEntity<ManagerProfile> assigned(@AuthenticationPrincipal AppUser user, @PathVariable UUID appointmentId) {
        return response(service.assigned(user, appointmentId));
    }

    private static <T> ResponseEntity<T> response(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
