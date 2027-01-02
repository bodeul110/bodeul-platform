package com.bodeul.core.appointment;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import com.bodeul.core.auth.AppUserRepository;
import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.auth.FirebaseAccountStatus;
import com.bodeul.core.consent.AdultPatientGuardianSharingPolicy.InformationScope;
import com.bodeul.core.consent.GuardianSharingConsentAccess;
import com.bodeul.core.session.ChatPortraits;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile(PreviewPaymentService.PROFILES)
@ConditionalOnProperty(name = {PreviewPaymentService.PROPERTY, PreviewCareDetailsService.PROPERTY}, havingValue = "true")
class PreviewManagerService implements ChatPortraits {
    private static final Pattern BARE_DOMAIN = Pattern.compile(
            "[\\p{L}\\d-]+\\.(?:[a-z]{2,63}|한국|xn--[a-z0-9-]+)(?![a-z0-9-])");

    record ManagerProfile(String displayName, String joinedOn, String introduction, String photoUrl,
                          List<String> badges, Integer completedCount, BigDecimal temperature, Long version,
                          @JsonInclude(JsonInclude.Include.NON_NULL) byte[] portrait) {
        @Override public String toString() { return "ManagerProfile[비공개]"; }
    }

    private final ManagerMatchService managers;
    private final ManagerMatchRepository matches;
    private final PreviewManagerRepository profiles;
    private final AppointmentRepository appointments;
    private final GuardianSharingConsentAccess consents;
    private final AppUserRepository users;

    PreviewManagerService(ManagerMatchService managers, ManagerMatchRepository matches,
                          PreviewManagerRepository profiles, AppointmentRepository appointments,
                          GuardianSharingConsentAccess consents, AppUserRepository users) {
        this.managers = managers;
        this.matches = matches;
        this.profiles = profiles;
        this.appointments = appointments;
        this.consents = consents;
        this.users = users;
    }

    List<ManagerMatchService.Offer> filtered(AppUser user, String sex, Integer minAge, Integer maxAge) {
        requirePreview();
        managers.requireApprovedManager(user);
        return matches.filtered(user.id(), sex, minAge, maxAge);
    }

    ManagerProfile own(AppUser user) {
        requirePreview();
        var account = managers.requireApprovedManager(user);
        return profile(account, profiles.read(user.id(), null, user.id()));
    }

    ManagerProfile update(AppUser user, long version, String introduction) {
        return update(user, version, introduction, null);
    }

    ManagerProfile update(AppUser user, long version, String introduction, String encoded) {
        String text = validateIntro(introduction);
        byte[] pixels = portrait(encoded);
        requirePreview();
        var account = managers.requireApprovedManager(user);
        return profile(account, pixels == null ? profiles.write(user.id(), version, text)
                : profiles.writePortrait(user.id(), version, text, pixels));
    }

    private static byte[] portrait(String encoded) {
        if (encoded == null) return null;
        if (encoded.isEmpty()) return new byte[0];
        if (encoded.length() == 8364) {
            try {
                byte[] pixels = Base64.getDecoder().decode(encoded);
                if (pixels.length == 56 * 56 * 2 && Base64.getEncoder().encodeToString(pixels).equals(encoded)) return pixels;
            } catch (IllegalArgumentException invalid) {
                // 실패한 문자열은 오류 응답에 포함하지 않는다.
            }
        }
        throw AppointmentException.invalidRequest("검수용 프로필 사진 형식을 확인해 주세요.");
    }

    @Override public Map<UUID, byte[]> allowedPortraits(AppUser actor, Map<UUID, UUID> assignments) {
        if (assignments.isEmpty() || (actor.role() != AppUserRole.PATIENT && actor.role() != AppUserRole.GUARDIAN)) {
            return Map.of();
        }
        // 사진이 있는 담당자만 요청 안에서 한 번 검증한다. 외부 심사 조회 후 배정과 동의를 다시 검사한다.
        Map<UUID, Boolean> checked = new HashMap<>();
        Map<UUID, UUID> approved = new HashMap<>();
        for (UUID id : profiles.chatPortraits(actor.id(), assignments).keySet()) {
            UUID manager = assignments.get(id);
            if (checked.computeIfAbsent(manager, this::isApproved)) approved.put(id, manager);
        }
        return profiles.chatPortraits(actor.id(), approved);
    }

    private boolean isApproved(UUID manager) {
        try {
            managers.requireApprovedManager(users.findById(manager).orElse(null));
            return true;
        } catch (AppointmentException denied) {
            return false;
        }
    }

    ManagerProfile assigned(AppUser actor, UUID appointmentId) {
        if (actor == null || (actor.role() != AppUserRole.PATIENT && actor.role() != AppUserRole.GUARDIAN)) {
            throw AppointmentException.permissionDenied();
        }
        requirePreview();
        var booking = appointments.findById(appointmentId).orElseThrow(AppointmentException::notFound);
        boolean participant = actor.role() == AppUserRole.PATIENT
                ? actor.id().equals(booking.patientUserId())
                : actor.id().equals(booking.guardianUserId()) && consents.isAllowed(actor, appointmentId,
                        booking.patientUserId(), booking.guardianUserId(), InformationScope.APPOINTMENT);
        if (!participant || booking.managerUserId() == null
                || !Set.of("MATCHED", "IN_PROGRESS", "COMPLETED").contains(booking.status())) {
            throw AppointmentException.permissionDenied();
        }
        var manager = users.findById(booking.managerUserId()).orElseThrow(AppointmentException::notFound);
        var account = managers.requireApprovedManager(manager);
        return profile(account, profiles.read(actor.id(), appointmentId, manager.id()));
    }

    private void requirePreview() {
        managers.requireEnabled();
        if (!matches.previewAvailable() || !profiles.available()) throw AppointmentException.matchingUnavailable();
    }

    private static ManagerProfile profile(FirebaseAccountStatus.Account account, PreviewManagerRepository.Summary row) {
        String joined = account.createdAt() == null ? null
                : account.createdAt().atZone(ZoneId.of("Asia/Seoul")).toLocalDate().toString();
        // 원본·파일명·임의의 자격 문자열은 내보내지 않는다.
        var badges = new java.util.ArrayList<String>();
        badges.add("병원 동행 매니저");
        if (row.badgeKinds().contains("CARE")) badges.add("요양보호사 자격증");
        if (row.badgeKinds().contains("PRIVATE")) badges.add("간병사 자격증 (민간자격)");
        if (row.badgeKinds().contains("DEMENTIA")) badges.add("치매교육 수료증");
        return new ManagerProfile(row.displayName(), joined, row.introduction(), null,
                List.copyOf(badges), row.completedCount(), row.temperature(), row.version(), row.portrait());
    }

    private static String validateIntro(String raw) {
        String text = raw.replace("\r\n", "\n").strip();
        if (text.codePointCount(0, text.length()) > 150 || text.codePoints().anyMatch(c ->
                (Character.isISOControl(c) && c != '\n') || Character.getType(c) == Character.SURROGATE)) {
            throw AppointmentException.invalidRequest("소개는 150자 이내의 문장으로 입력해 주세요.");
        }
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
                .replace('。', '.');
        if (normalized.contains("@") || normalized.contains("://") || normalized.contains("www.")
                || BARE_DOMAIN.matcher(normalized).find()
                || normalized.codePoints().filter(Character::isDigit).count() >= 7) {
            throw AppointmentException.invalidRequest("소개에서 연락처와 외부 링크를 빼 주세요.");
        }
        return text;
    }
}
