package com.bodeul.core.session;

import java.util.List;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.session.PreviewRouteVideoStore.Asset;
import com.bodeul.core.session.PreviewRouteVideoStore.Pair;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("preview & database & !production")
@RequestMapping("/api/companion-sessions/{sessionId}/route-video")
class PreviewRouteVideoController {
    private final PreviewRouteVideoAccess access;
    private final PreviewRouteVideoStore store;

    PreviewRouteVideoController(PreviewRouteVideoAccess access, PreviewRouteVideoStore store) {
        this.access = access;
        this.store = store;
    }

    record Manifest(String assetId, String version, List<Asset> segments) {}

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Manifest> manifest(@AuthenticationPrincipal AppUser user, @PathVariable UUID sessionId) {
        Pair pair = authorized(user, sessionId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new Manifest(pair.id(), pair.version(), List.of(pair.clinic().asset(), pair.entrance().asset())));
    }

    @GetMapping("/{segment}")
    ResponseEntity<byte[]> part(@AuthenticationPrincipal AppUser user, @PathVariable UUID sessionId,
            @PathVariable String segment, @RequestHeader(value = "If-Match", defaultValue = "") String tag,
            @RequestParam int offset) {
        Pair pair = authorized(user, sessionId);
        var pin = pair.find(segment);
        if (!("\"" + pin.asset().sha256() + "\"").equals(tag)) throw CompanionSessionException.stateConflict();
        byte[] bytes = store.read(pair, pin, offset);
        // 마지막 조각을 보내기 전에도 권한을 확인한다. 전송 대기 중에는 DB 연결을 잡아 두지 않는다.
        if (offset + bytes.length == pin.asset().size()) authorized(user, sessionId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_OCTET_STREAM)
                .eTag(tag).body(bytes);
    }

    private Pair authorized(AppUser user, UUID sessionId) {
        Pair pair = store.approved().orElseThrow(CompanionSessionException::notFound);
        if (!access.permits(user, sessionId, pair.id(), pair.version())) {
            throw CompanionSessionException.permissionDenied();
        }
        return pair;
    }
}
