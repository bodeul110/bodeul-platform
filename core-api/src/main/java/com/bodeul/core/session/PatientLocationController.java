package com.bodeul.core.session;

import java.time.Instant;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRepository.AppUser;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile(PatientLocationService.PROFILES)
@ConditionalOnProperty(name = PatientLocationService.PROPERTY, havingValue = "true")
@RequestMapping("/api/companion-sessions/{sessionId}/patient-location")
class PatientLocationController {

    private final PatientLocationService service;

    PatientLocationController(PatientLocationService service) {
        this.service = service;
    }

    @GetMapping
    ResponseEntity<PatientLocationService.State> read(
            @AuthenticationPrincipal AppUser actor, @PathVariable UUID sessionId) {
        return noStore(service.read(actor, sessionId));
    }

    @PostMapping("/consent")
    ResponseEntity<PatientLocationService.State> start(
            @AuthenticationPrincipal AppUser actor, @PathVariable UUID sessionId,
            @RequestBody Consent request) {
        return noStore(service.start(actor, sessionId, request.consent()));
    }

    @PostMapping
    ResponseEntity<PatientLocationService.State> record(
            @AuthenticationPrincipal AppUser actor, @PathVariable UUID sessionId, @RequestBody Point point) {
        return noStore(service.record(actor, sessionId, point.shareId(), point.latitude(),
                point.longitude(), point.capturedAt()));
    }

    @DeleteMapping
    ResponseEntity<PatientLocationService.State> stop(
            @AuthenticationPrincipal AppUser actor, @PathVariable UUID sessionId) {
        return noStore(service.stop(actor, sessionId));
    }

    private ResponseEntity<PatientLocationService.State> noStore(PatientLocationService.State state) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(state);
    }

    record Consent(boolean consent) { }

    record Point(UUID shareId, Double latitude, Double longitude, Instant capturedAt) { }
}
