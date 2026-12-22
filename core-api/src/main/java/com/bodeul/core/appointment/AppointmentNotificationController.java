package com.bodeul.core.appointment;

import java.util.List;

import com.bodeul.core.auth.AppUserRepository.AppUser;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile({"database", "notification-test"})
class AppointmentNotificationController {
    private final AppointmentNotificationService service;

    AppointmentNotificationController(AppointmentNotificationService service) {
        this.service = service;
    }

    @GetMapping("/api/appointments/notifications")
    ResponseEntity<Inbox> notifications(@AuthenticationPrincipal AppUser user) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Inbox(service.list(user)));
    }

    record Inbox(List<AppointmentNotificationService.Notice> notifications) {
    }
}
