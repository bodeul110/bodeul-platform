package com.bodeul.core.auth;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("preview & !production")
@ConditionalOnProperty(name = "bodeul.email-recovery.enabled", havingValue = "true")
@RequestMapping("/api/auth/password-recovery")
class EmailRecoveryController {
    private static final Pattern EMAIL = Pattern.compile(
            "[a-z0-9._%+\\-]{1,64}@[a-z0-9-]+(?:[.][a-z0-9-]+)+");
    private final EmailRecoveryService service;

    EmailRecoveryController(EmailRecoveryService service) {
        this.service = service;
    }

    @PostMapping("/request")
    ResponseEntity<Map<String, String>> request(@RequestBody Map<String, String> input) {
        String email = address(input.get("email"));
        RecoveryDevice device = RecoveryDevice.parse(input.get("device"));
        if (email == null || device == null || input.size() != 2) return invalid();
        return reply(service.request(email, device));
    }

    @PostMapping("/verify")
    ResponseEntity<Map<String, String>> verify(@RequestBody Map<String, String> input) {
        String email = address(input.get("email"));
        String code = input.get("code");
        String session = input.get("session");
        RecoveryDevice device = RecoveryDevice.parse(input.get("device"));
        if (input.size() != 4 || device == null || email == null || code == null || !code.matches("[0-9]{6}")
                || session == null || session.length() != 36) return invalid();
        UUID id;
        try {
            id = UUID.fromString(session);
        } catch (IllegalArgumentException invalid) {
            return invalid();
        }
        return reply(service.verify(email, id, code, device));
    }

    private static String address(String raw) {
        if (raw == null || raw.length() > 254) return null;
        String email = raw.trim().toLowerCase(Locale.ROOT);
        return EMAIL.matcher(email).matches() ? email : null;
    }

    private static ResponseEntity<Map<String, String>> reply(Map<String, String> result) {
        int status = switch (result.getOrDefault("error", "")) {
            case "limited" -> 429;
            case "unavailable" -> 503;
            case "" -> 200;
            default -> 400;
        };
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(result);
    }

    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    ResponseEntity<Map<String, String>> invalid() {
        return reply(Map.of("error", "invalid"));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, String>> unavailable() {
        return reply(Map.of("error", "unavailable"));
    }
}
