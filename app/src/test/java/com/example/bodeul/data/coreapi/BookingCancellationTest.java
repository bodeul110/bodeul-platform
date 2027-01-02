package com.example.bodeul.data.coreapi;

import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.BookingCancellation;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public class BookingCancellationTest {
    private final User patient = new User("qa", UserRole.PATIENT, "검증", "", "");

    private static AppointmentRequest row(String id) {
        AppointmentRequest row = new AppointmentRequest(id, "qa", "", "테스트 병원", "", "2099-03-01 10:00", "", "",
                AppointmentStatus.REQUESTED, "");
        row.setServerVersion(17);
        return row;
    }

    @Test public void legacyAutomationSendsOnlyTheFrozenVersion() throws Exception {
        AppointmentRequest request = row("a");
        BookingCancellation displayed = BookingCancellation.capture(patient, request);
        assertTrue(displayed.matches(patient, request));
        request.setServerVersion(18);
        assertFalse(displayed.matches(patient, request));
        JSONObject body = CoreApiAppointmentClient.cancellationBody(displayed);
        assertEquals(1, body.length());
        assertEquals(17, body.getLong("version"));
        request.setServerVersion(-1);
        assertThrows(JSONException.class, () ->
                CoreApiAppointmentClient.cancellationBody(BookingCancellation.capture(patient, request)));
    }

    @Test public void reasonDoesNotChangeTheSnapshotOrAdoptNewerVersion() throws Exception {
        AppointmentRequest request = row("a");
        BookingCancellation confirmed = BookingCancellation.capture(patient, request)
                .withReason("OTHER", "  일정 변경\n검증 메모  ");
        assertTrue(confirmed.matches(patient, request));
        request.setServerVersion(18);
        assertFalse(confirmed.matches(patient, request));
        JSONObject body = CoreApiAppointmentClient.cancellationBody(confirmed);
        assertEquals(3, body.length());
        assertEquals(17, body.getLong("version"));
        assertEquals("OTHER", body.getString("reasonCode"));
        assertEquals("일정 변경\n검증 메모", body.getString("memo"));
        assertFalse(confirmed.toString().contains("검증 메모"));
    }

    @Test public void onlyOtherAcceptsMemoAndUnicodeLimitCountsCodePoints() throws Exception {
        BookingCancellation snapshot = BookingCancellation.capture(patient, row("a"));
        for (String code : new String[]{"PERSONAL", "HEALTH", "TRANSPORT"}) {
            JSONObject body = CoreApiAppointmentClient.cancellationBody(snapshot.withReason(code, ""));
            assertEquals(code, body.getString("reasonCode"));
            assertEquals("", body.getString("memo"));
            assertThrows(JSONException.class, () ->
                    CoreApiAppointmentClient.cancellationBody(snapshot.withReason(code, "숨은 메모")));
        }
        String boundary = new String(Character.toChars(0x20000)).repeat(100);
        assertEquals(boundary, CoreApiAppointmentClient.cancellationBody(snapshot.withReason("OTHER", boundary)).getString("memo"));
        for (String memo : new String[]{"  ", boundary + "가", "잘못된\0사유"}) {
            assertThrows(JSONException.class, () ->
                    CoreApiAppointmentClient.cancellationBody(snapshot.withReason("OTHER", memo)));
        }
        assertThrows(JSONException.class, () ->
                CoreApiAppointmentClient.cancellationBody(snapshot.withReason("UNSUPPORTED", "")));
    }

    @Test public void parsesSavedOrRedactedCancellationWithoutConfusingOlderRows() throws Exception {
        JSONObject response = new JSONObject().put("status", "CANCELED");
        assertNull(CoreApiAppointmentClient.parseRequest(response, "a", 15).getCancellation());
        JSONObject entry = new JSONObject().put("actorRole", "PATIENT").put("reasonCode", "OTHER")
                .put("memo", "검증 메모").put("canceledAt", "2028-02-28T01:31:00.123456Z");
        response.put("cancellation", entry);
        var saved = CoreApiAppointmentClient.parseRequest(response, "a", 16).getCancellation();
        assertEquals(UserRole.PATIENT, saved.actorRole());
        assertEquals("검증 메모", saved.memo());
        assertFalse(saved.toString().contains("검증 메모"));
        entry.put("actorRole", "MANAGER").put("memo", JSONObject.NULL);
        response.put("status", "REQUESTED");
        var released = CoreApiAppointmentClient.parseRequest(response, "a", 17).getCancellation();
        assertEquals(UserRole.MANAGER, released.actorRole());
        assertEquals("", released.memo());
        assertEquals("2028-02-28T01:31:00.123456Z", released.canceledAt());
        entry.put("actorRole", "GUARDIAN");
        assertThrows(JSONException.class, () -> CoreApiAppointmentClient.parseRequest(response, "a", 18));
    }

    @Test public void releaseClearsManagerAndNewAssignmentUsesTheCurrentContact() {
        AppointmentRequest request = row("a");
        assertNull(CoreApiBookingRepository.currentManager(request));
        request.assignManager("old");
        request.setManagerProfile("기존", "01000000001", "");
        assertEquals("기존", CoreApiBookingRepository.currentManager(request).getName());
        request.setStatus(AppointmentStatus.REQUESTED);
        assertNull(CoreApiBookingRepository.currentManager(request));
        request.assignManager("new");
        request.setManagerProfile("신규", "01000000002", "");
        User manager = CoreApiBookingRepository.currentManager(request);
        assertEquals("new", manager.getId());
        assertEquals("01000000002", manager.getPhone());
    }

    @Test public void changesToActorStatusPaymentOrBookingInvalidateConfirmation() {
        AppointmentRequest request = row("a");
        BookingCancellation displayed = BookingCancellation.capture(patient, request);
        assertFalse(displayed.matches(patient, row("b")));
        assertFalse(displayed.matches(new User("other", UserRole.PATIENT, "", "", ""), request));
        assertFalse(displayed.matches(null, request));
        for (UserRole role : new UserRole[]{UserRole.GUARDIAN, UserRole.MANAGER}) {
            User other = new User("qa", role, "", "", "");
            assertNull(BookingCancellation.capture(other, request));
            assertFalse(displayed.matchesUser(other));
        }
        request.setPreviewPayment("2099-04-01T01:00:00Z", 9);
        assertFalse(displayed.matches(patient, request));
        request = row("a");
        request.setStatus(AppointmentStatus.MATCHED);
        assertFalse(displayed.matches(patient, request));
        assertNotNull(BookingCancellation.capture(patient, request));
        request.setStatus(AppointmentStatus.IN_PROGRESS);
        assertNull(BookingCancellation.capture(patient, request));
        request.setStatus(AppointmentStatus.CANCELED);
        assertNull(BookingCancellation.capture(patient, request));
    }
}
