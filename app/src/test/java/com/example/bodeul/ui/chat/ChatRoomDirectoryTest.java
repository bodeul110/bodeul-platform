package com.example.bodeul.ui.chat;

import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.ChatRoomUpdate;
import com.example.bodeul.domain.model.ManagerSchedule;
import com.example.bodeul.domain.model.ManagerSchedule.Action;
import com.example.bodeul.domain.model.SessionStatus;
import com.example.bodeul.domain.model.UserRole;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class ChatRoomDirectoryTest {
    private AppointmentRequest row(String id,String hospital,AppointmentStatus state) {
        return new AppointmentRequest(id,"p","g",hospital,"","","","",state,"m");
    }
    @Test public void onlyPatientCanBrowseCompletedAndOnlyEligibleIdsAreListedOnce() {
        List<AppointmentRequest> rows = Arrays.asList(row("a","새봄",AppointmentStatus.MATCHED),
                row("a","중복",AppointmentStatus.MATCHED),row("b","가을",AppointmentStatus.COMPLETED),
                row("c","요청",AppointmentStatus.REQUESTED),row("d","취소",AppointmentStatus.CANCELED),null);
        assertEquals(2,ChatRoomDirectory.client(UserRole.PATIENT,rows).size());
        assertEquals("a",ChatRoomDirectory.client(UserRole.GUARDIAN,rows).get(0).id);
        assertEquals(1,ChatRoomDirectory.client(UserRole.GUARDIAN,rows).size());
        assertTrue(ChatRoomDirectory.client(UserRole.MANAGER,rows).isEmpty());
        assertTrue(ChatRoomDirectory.manager(null).isEmpty());
    }
    @Test public void managerOnlySeesAssignedActiveRoomsOnceAndNoRoomsWhenLookupFails() {
        List<AppointmentRequest> rows = Arrays.asList(row("a","예약",AppointmentStatus.MATCHED),
                row("a","중복",AppointmentStatus.MATCHED), row("b","진행",AppointmentStatus.IN_PROGRESS),
                row("c","종료",AppointmentStatus.COMPLETED), row("d","마감",AppointmentStatus.IN_PROGRESS),
                row("e","취소",AppointmentStatus.CANCELED), row("f","미확인",AppointmentStatus.MATCHED));
        java.util.Map<String, Action> actions = new java.util.HashMap<>();
        actions.put("a", Action.START);
        actions.put("b", Action.RESUME);
        actions.put("c", Action.REPORT_RETRY);
        actions.put("d", Action.JOURNAL);
        actions.put("e", Action.START);
        List<ChatRoomDirectory.Room> rooms = ChatRoomDirectory.assigned(new ManagerSchedule(rows, actions, false));
        assertEquals(2, rooms.size());
        assertEquals("a", rooms.get(0).id);
        assertEquals("b", rooms.get(1).id);
        assertTrue(ChatRoomDirectory.assigned(new ManagerSchedule(rows, actions, true)).isEmpty());
    }

    @Test public void careEndAndReportRetryAreNotChatPermissions() {
        assertEquals(Action.START, Action.resolve(AppointmentStatus.MATCHED, SessionStatus.READY, false, false));
        assertEquals(Action.RESUME, Action.resolve(AppointmentStatus.IN_PROGRESS, SessionStatus.PAYMENT, false, false));
        assertEquals(Action.JOURNAL, Action.resolve(AppointmentStatus.IN_PROGRESS, SessionStatus.CARE_ENDED, true, false));
        assertEquals(Action.JOURNAL, Action.resolve(AppointmentStatus.IN_PROGRESS, SessionStatus.PAYMENT, true, false));
        assertEquals(Action.REPORT_RETRY, Action.resolve(AppointmentStatus.COMPLETED, SessionStatus.COMPLETED, true, true));
        assertEquals(Action.NONE, Action.resolve(AppointmentStatus.COMPLETED, SessionStatus.COMPLETED, true, false));
        assertEquals(Action.NONE, Action.resolve(AppointmentStatus.CANCELED, SessionStatus.MEETING, false, false));
        assertEquals(Action.NONE, Action.resolve(AppointmentStatus.MATCHED, SessionStatus.CANCELED, false, false));
        assertEquals(Action.NONE, Action.resolve(AppointmentStatus.REQUESTED, SessionStatus.READY, false, false));
    }

    @Test public void unreadOnlyUsesIntersectionAndOrdersByLatestWithinEveryTab() {
        List<ChatRoomDirectory.Room> candidates = ChatRoomDirectory.client(UserRole.PATIENT, Arrays.asList(
                row("a", "한빛", AppointmentStatus.MATCHED), row("b", "새봄", AppointmentStatus.IN_PROGRESS),
                row("c", "한빛2", AppointmentStatus.COMPLETED), row("d", "만료", AppointmentStatus.MATCHED)));
        List<ChatRoomDirectory.Room> rooms = ChatRoomDirectory.withActivity(candidates, Map.of(
                "a", new ChatRoomUpdate(0, false), "b", new ChatRoomUpdate(3000, true),
                "c", new ChatRoomUpdate(3000, true), "unknown", new ChatRoomUpdate(9000, true)));
        assertEquals(3, rooms.size());
        assertEquals("b", rooms.get(0).id);
        assertEquals("c", rooms.get(1).id);
        assertEquals("a", rooms.get(2).id);
        assertFalse(candidates.get(1).unread);
        assertEquals(2, ChatRoomDirectory.filter(rooms, ChatRoomDirectory.Filter.UNREAD, "").size());
        assertEquals("c", ChatRoomDirectory.filter(rooms, ChatRoomDirectory.Filter.UNREAD, " 한빛 ").get(0).id);
        assertTrue(ChatRoomDirectory.withActivity(candidates, Map.of()).isEmpty());
    }

    @Test public void searchCombinesReservationStateWithoutInventingUnreadCounts() {
        List<ChatRoomDirectory.Room> rooms = ChatRoomDirectory.client(UserRole.PATIENT, Arrays.asList(
                row("m","Alpha",AppointmentStatus.MATCHED),row("p","Alpha",AppointmentStatus.IN_PROGRESS),
                row("c","Beta",AppointmentStatus.COMPLETED)));
        assertEquals("p",ChatRoomDirectory.filter(rooms,ChatRoomDirectory.Filter.ACTIVE," ALp ").get(0).id);
        assertEquals("c",ChatRoomDirectory.filter(rooms,ChatRoomDirectory.Filter.COMPLETE,"beta").get(0).id);
        assertTrue(ChatRoomDirectory.filter(rooms,ChatRoomDirectory.Filter.UNREAD,"").isEmpty());
        assertTrue(ChatRoomDirectory.filter(rooms,ChatRoomDirectory.Filter.ACTIVE,"beta").isEmpty());
    }

    @Test public void onlyCurrentAssignmentRetainsPortraitAndOldResponsesKeepInitials() {
        var rooms = ChatRoomDirectory.client(UserRole.PATIENT, List.of(
                row("a","새봄",AppointmentStatus.MATCHED), row("b","가을",AppointmentStatus.COMPLETED),
                row("c","한빛",AppointmentStatus.IN_PROGRESS)));
        var pixels = new ChatRoomUpdate(0, false, 0, "", "sample");
        var result = ChatRoomDirectory.withActivity(rooms, Map.of(
                "a", pixels, "b", pixels, "c", new ChatRoomUpdate(0, false)));
        assertEquals("sample", result.get(0).portrait);
        assertEquals("", result.get(1).portrait);
        assertEquals("", result.get(2).portrait);
        assertFalse(pixels.toString().contains("sample"));
    }
}
