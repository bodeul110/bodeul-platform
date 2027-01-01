package com.bodeul.core.session;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.consent.AdultPatientGuardianSharingPolicy.InformationScope;
import com.bodeul.core.consent.GuardianSharingConsentAccess;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("database")
class ChatActivityService {
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Item(String appointmentId, long lastMessageAtMillis, boolean unread, Integer unreadCount, String preview,
                byte[] portrait) {
        Item(String id, long time, boolean unread, Integer count, String preview) {
            this(id, time, unread, count, preview, null);
        }
        @Override public String toString() { return "Item[채팅 요약]"; }
    }

    private final ChatActivitySource source;
    private final GuardianSharingConsentAccess consent;
    private ChatPortraits portraits;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void attachPortraits(ChatPortraits service) { this.portraits = service; }

    ChatActivityService(ChatActivitySource source, GuardianSharingConsentAccess consent) {
        this.source = source;
        this.consent = consent;
    }

    @Transactional(readOnly = true)
    public List<Item> list(AppUser user, boolean includePreview) {
        return list(user, includePreview, false);
    }

    public List<Item> withPortraits(AppUser user) {
        return list(user, true, portraits != null);
    }

    private List<Item> list(AppUser user, boolean includePreview, boolean photos) {
        if (user == null || user.id() == null || (user.role() != AppUserRole.PATIENT
                && user.role() != AppUserRole.GUARDIAN && user.role() != AppUserRole.MANAGER)) {
            throw CompanionSessionException.permissionDenied();
        }
        var visible = source.listChatActivity(user.id(), user.role(), includePreview).stream()
                .filter(room -> canSee(user, room)).toList();
        Map<UUID, UUID> assignments = new LinkedHashMap<>();
        if (photos && user.role() != AppUserRole.MANAGER) {
            for (var room : visible) {
                if (!room.ended() && room.managerId() != null) assignments.put(room.appointmentId(), room.managerId());
            }
        }
        Map<UUID, byte[]> thumbnails = assignments.isEmpty() ? Map.of() : portraits.allowedPortraits(user, assignments);
        List<Item> result = new ArrayList<>();
        for (var room : visible) {
            // 매니저 승인 확인 중 동의가 철회되면 사진뿐 아니라 기존 채팅 미리보기도 내보내지 않는다.
            if (!assignments.isEmpty() && user.role() == AppUserRole.GUARDIAN && !canSee(user, room)) continue;
            // 기존 예약 목록은 이전 ID를 우선하되 보호자에게는 공개하지 않는다.
            String id = user.role() != AppUserRole.GUARDIAN && room.legacyId() != null && !room.legacyId().isBlank()
                    ? room.legacyId().trim() : room.appointmentId().toString();
            long time = room.lastMessageAt() == null ? 0 : room.lastMessageAt().toEpochMilli();
            int unreadCount = time > 0 ? room.unreadCount() : 0;
            String preview = includePreview && time > 0 && room.preview() != null
                    ? room.preview().replaceAll("[\\p{Cc}\\p{Z}]+", " ").strip() : null;
            result.add(new Item(id, time, unreadCount > 0, includePreview ? unreadCount : null, preview,
                    thumbnails.get(room.appointmentId())));
        }
        return List.copyOf(result);
    }

    private boolean canSee(AppUser user, ChatActivitySource.Room room) {
        return switch (user.role()) {
            case PATIENT -> user.id().equals(room.patientId());
            case MANAGER -> user.id().equals(room.managerId()) && !room.ended();
            case GUARDIAN -> {
                if (!user.id().equals(room.guardianId()) || room.ended()) yield false;
                var scopes = consent.allowedScopes(user, room.appointmentId(), room.patientId(), room.guardianId());
                yield scopes.contains(InformationScope.APPOINTMENT) && scopes.contains(InformationScope.CHAT);
            }
            default -> false;
        };
    }
}
