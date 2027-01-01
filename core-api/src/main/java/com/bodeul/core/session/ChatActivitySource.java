package com.bodeul.core.session;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.bodeul.core.auth.AppUserRole;

interface ChatActivitySource {
    record Room(UUID appointmentId, String legacyId, UUID patientId, UUID guardianId, UUID managerId,
                boolean ended, Instant lastMessageAt, int unreadCount, String preview) {
        @Override public String toString() { return "Room[채팅 요약]"; }
    }

    List<Room> listChatActivity(UUID userId, AppUserRole role, boolean includePreview);
}
