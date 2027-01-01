package com.bodeul.core.appointment;

import java.util.List;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/appointments/manager-matches")
@Profile({"database", "manager-match-test"})
class ManagerMatchController {
    private final ManagerMatchService service;

    private final ApplicationEventPublisher events;

    ManagerMatchController(ManagerMatchService service, ApplicationEventPublisher events) {
        this.service = service;
        this.events = events;
    }

    @GetMapping
    ResponseEntity<Offers> list(@AuthenticationPrincipal AppUser user) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Offers(service.list(user)));
    }

    @PostMapping("/{appointmentId}")
    ResponseEntity<Claim> claim(@AuthenticationPrincipal AppUser user, @PathVariable UUID appointmentId,
            @RequestBody JsonNode body) {
        // 매니저 ID, 확정 상태, 환자 정보는 요청으로 지정할 수 없다.
        if (body == null || !body.isObject() || body.size() != 1 || !body.path("version").isIntegralNumber()
                || !body.path("version").canConvertToLong() || body.path("version").longValue() < 0) {
            throw AppointmentException.invalidRequest("목록에서 확인한 예약 버전만 보내 주세요.");
        }
        UUID session = service.claim(user, appointmentId, body.get("version").longValue());
        events.publishEvent(new AppointmentInboxRefresh(appointmentId, session == null));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new Claim(appointmentId, session, session == null));
    }

    @PostMapping("/{appointmentId}/release")
    ResponseEntity<Release> release(@AuthenticationPrincipal AppUser user, @PathVariable UUID appointmentId,
                                    @RequestBody JsonNode body) {
        service.release(user, appointmentId, CancellationRequest.parse(body));
        events.publishEvent(new AppointmentInboxRefresh(appointmentId, true));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Release(appointmentId, "REQUESTED"));
    }

    record Release(UUID appointmentId, String status) {}
    record Offers(List<ManagerMatchService.Offer> offers) {}
    record Claim(UUID appointmentId, UUID sessionId,
            @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean depositPending) {}
}
