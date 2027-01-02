package com.bodeul.core.appointment;

import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.auth.FirebaseAccountStatus;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile(PreviewPaymentService.PROFILES)
@ConditionalOnProperty(name = {PreviewPaymentService.PROPERTY, PreviewCareDetailsService.PROPERTY,
        "bodeul.manager-matching.enabled"}, havingValue = "true")
class PreviewQualificationService {
    private static final Set<String> KINDS = Set.of("CARE", "PRIVATE", "DEMENTIA");
    private static final int PIXEL_BYTES = 128 * 128 * 2;
    private static final int ENCODED_LENGTH = ((PIXEL_BYTES + 2) / 3) * 4;

    record Items(List<Item> items) {}
    record Item(String kind, String status, long version, byte[] image, Instant updatedAt) {
        @Override public String toString() { return "Item[선택 자격 비공개]"; }
    }

    private final FirebaseAccountStatus accounts;
    private final PreviewQualificationRepository repository;

    PreviewQualificationService(FirebaseAccountStatus accounts, PreviewQualificationRepository repository) {
        this.accounts = accounts;
        this.repository = repository;
    }

    Items own(AppUser user) {
        return new Items(repository.read(activeManager(user)));
    }

    Items submit(AppUser user, String kind, long version, String image, boolean publishOnApproval) {
        if (kind == null || !KINDS.contains(kind) || version < 0 || version == Long.MAX_VALUE
                || image == null || (image.isEmpty() && (version == 0 || publishOnApproval))
                || (!image.isEmpty() && version == Long.MAX_VALUE - 1)) {
            throw AppointmentException.invalidRequest("선택 자격 항목과 버전을 확인해 주세요.");
        }
        byte[] pixels = decode(image);
        return new Items(repository.write(activeManager(user), kind, version, pixels, publishOnApproval));
    }

    // 선택 항목은 필수 서류 승인과 독립적이다. 외부 계정 확인이 끝난 다음에만 DB 트랜잭션을 시작한다.
    private UUID activeManager(AppUser user) {
        if (user == null || user.id() == null || user.role() != AppUserRole.MANAGER
                || user.firebaseUid() == null || user.firebaseUid().isBlank()) {
            throw AppointmentException.qualificationForbidden();
        }
        try {
            if (!accounts.isActive(user.firebaseUid())) throw AppointmentException.qualificationForbidden();
        } catch (FirebaseAccountStatus.UnavailableException unavailable) {
            throw AppointmentException.qualificationUnavailable();
        }
        return user.id();
    }

    private static byte[] decode(String image) {
        if (image.isEmpty()) return new byte[0];
        if (image.length() == ENCODED_LENGTH) {
            try {
                byte[] pixels = Base64.getDecoder().decode(image);
                if (pixels.length == PIXEL_BYTES && Base64.getEncoder().encodeToString(pixels).equals(image)) {
                    return pixels;
                }
            } catch (IllegalArgumentException malformed) {
                // 변환 예외에 포함될 수 있는 입력값을 응답과 로그에 남기지 않는다.
            }
        }
        throw AppointmentException.invalidRequest("검수용 128 × 128 이미지를 다시 선택해 주세요.");
    }
}
