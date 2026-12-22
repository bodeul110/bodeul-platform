package com.bodeul.core.session;

import java.util.List;

import com.bodeul.core.auth.AppUserRepository.AppUser;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile({"database", "chat-activity-test"})
class ChatActivityController {
    private final ChatActivityService service;

    ChatActivityController(ChatActivityService service) {
        this.service = service;
    }

    @GetMapping("/api/companion-sessions/chat-activity")
    ResponseEntity<Rooms> rooms(@AuthenticationPrincipal AppUser user) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Rooms(service.list(user)));
    }

    record Rooms(List<ChatActivityService.Item> rooms) {
    }
}
