package com.bodeul.core.account;

import java.util.Set;

import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("preview & database & !production")
@ConditionalOnProperty(name = "FIREBASE_PROJECT_ID", havingValue = "bodeul-dev")
class PreviewAndroidReleaseController {
    private static final Set<AppUserRole> MEMBERS = Set.of(
            AppUserRole.PATIENT, AppUserRole.GUARDIAN, AppUserRole.MANAGER);
    private final String version;
    private final String channel;

    PreviewAndroidReleaseController(@Value("${BODEUL_PREVIEW_ANDROID_VERSION_CODE:1}") String version,
                                    @Value("${BODEUL_PREVIEW_ANDROID_CHANNEL:TEAM}") String channel) {
        this.version = version;
        this.channel = channel;
    }

    // 임의의 APK 주소는 배포 설정이나 응답에 넣지 않는다. 설치 경로는 앱이 결정한다.
    @GetMapping("/api/account/preview-android-release")
    ResponseEntity<Release> current(@AuthenticationPrincipal AppUser member) {
        if (!MEMBERS.contains(member.role())) return ResponseEntity.status(403).build();
        if (!Set.of("TEAM", "PLAY", "FIREBASE").contains(channel)
                || !version.matches("[1-9][0-9]{0,9}") || Long.parseLong(version) > 2_100_000_000L) {
            return ResponseEntity.status(503).cacheControl(CacheControl.noStore()).build();
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new Release(Integer.parseInt(version), channel));
    }

    record Release(int versionCode, String channel) {}
}
