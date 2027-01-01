package com.example.bodeul.ui.chat;

import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.ChatRoomUpdate;
import com.example.bodeul.domain.model.ManagerDashboard;
import com.example.bodeul.domain.model.ManagerSchedule;
import com.example.bodeul.domain.model.SessionStatus;
import com.example.bodeul.domain.model.UserRole;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 인증된 예약과 채팅 요약만 결합한다. 첨부 및 읽음 처리는 상세 화면에서만 요청한다. */
public final class ChatRoomDirectory {
    public enum Filter { ALL, UNREAD, ACTIVE, COMPLETE }
    public static final class Room {
        public final String id, counterpart, hospital;
        public final AppointmentStatus status;
        public final long lastMessageAtMillis;
        public final boolean unread;
        public final int unreadCount;
        public final String preview;
        public final String portrait;

        private Room(Room room, ChatRoomUpdate update) {
            id = room.id;
            hospital = room.hospital;
            counterpart = room.counterpart;
            status = room.status;
            lastMessageAtMillis = update.lastMessageAtMillis();
            unread = update.unread();
            unreadCount = update.unreadCount();
            preview = update.preview();
            portrait = status == AppointmentStatus.COMPLETED || update.portrait() == null ? "" : update.portrait();
        }

        private Room(AppointmentRequest r, UserRole role) {
            id = r.getId();
            hospital = clean(r.getHospitalName());
            counterpart = role == UserRole.GUARDIAN ? "" :
                    clean(role == UserRole.MANAGER ? r.getPatientName() : r.getManagerName());
            status = r.getStatus();
            lastMessageAtMillis = 0;
            unread = false;
            unreadCount = 0;
            preview = "";
            portrait = "";
        }
    }
    private ChatRoomDirectory() {}
    private static String clean(String s) { return s == null ? "" : s.trim(); }
    public static List<Room> client(UserRole role, List<AppointmentRequest> rows) {
        Map<String, Room> result = new LinkedHashMap<>();
        if ((role == UserRole.PATIENT || role == UserRole.GUARDIAN) && rows != null)
            for (AppointmentRequest r : rows) {
                if (r == null || clean(r.getId()).isEmpty()) continue;
                if (r.getStatus() == AppointmentStatus.IN_PROGRESS || r.getStatus() == AppointmentStatus.MATCHED
                        || (role == UserRole.PATIENT && r.getStatus() == AppointmentStatus.COMPLETED))
                    result.putIfAbsent(r.getId(), new Room(r, role));
            }
        return new ArrayList<>(result.values());
    }
    public static List<Room> assigned(ManagerSchedule schedule) {
        Map<String, Room> result = new LinkedHashMap<>();
        if (schedule != null && !schedule.actionsUnavailable) for (AppointmentRequest r : schedule.appointments) {
            if (r == null || clean(r.getId()).isEmpty() || !schedule.actionFor(r.getId()).allowsChat()) continue;
            if (r.getStatus() == AppointmentStatus.MATCHED || r.getStatus() == AppointmentStatus.IN_PROGRESS)
                result.putIfAbsent(r.getId(), new Room(r, UserRole.MANAGER));
        }
        return new ArrayList<>(result.values());
    }

    public static List<Room> manager(ManagerDashboard d) {
        if (d == null || d.getSession() == null || d.getAppointmentRequest() == null) return Collections.emptyList();
        AppointmentRequest r = d.getAppointmentRequest();
        SessionStatus s = d.getSession().getStatus();
        if (clean(r.getId()).isEmpty() || !r.getId().equals(d.getSession().getAppointmentRequestId())
                || d.getSession().getCareEndedAtMillis() > 0 || s == null
                || s == SessionStatus.CANCELED || s == SessionStatus.CARE_ENDED || s == SessionStatus.COMPLETED
                || (r.getStatus() != AppointmentStatus.MATCHED && r.getStatus() != AppointmentStatus.IN_PROGRESS))
            return Collections.emptyList();
        return Collections.singletonList(new Room(r, UserRole.MANAGER));
    }

    /** 예약과 채팅 권한이 모두 확인된 방만 남긴다. 같은 시각이거나 빈 방이면 예약 순서를 유지한다. */
    public static List<Room> withActivity(List<Room> rooms, Map<String, ChatRoomUpdate> updates) {
        List<Room> result = new ArrayList<>();
        for (Room room : rooms) {
            ChatRoomUpdate update = updates.get(room.id);
            if (update != null) result.add(new Room(room, update));
        }
        result.sort((a, b) -> Long.compare(b.lastMessageAtMillis, a.lastMessageAtMillis));
        return result;
    }

    public static List<Room> filter(List<Room> rooms, Filter filter, String search) {
        String term = clean(search).toLowerCase(Locale.ROOT);
        List<Room> result = new ArrayList<>();
        for (Room r : rooms) {
            if ((filter == Filter.UNREAD && !r.unread) || (filter == Filter.COMPLETE && r.status != AppointmentStatus.COMPLETED)
                    || (filter == Filter.ACTIVE && r.status != AppointmentStatus.IN_PROGRESS)) continue;
            if (r.hospital.toLowerCase(Locale.ROOT).contains(term) || r.counterpart.toLowerCase(Locale.ROOT).contains(term))
                result.add(r);
        }
        return result;
    }
}
