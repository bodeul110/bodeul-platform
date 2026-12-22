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
        AppointmentRequest row = new AppointmentRequest(id, "qa", "", "테스트 병원", "", "", "", "",
                AppointmentStatus.REQUESTED, "");
        row.setServerVersion(17);
        return row;
    }

    @Test public void versionIsFrozenAndTheOnlyFieldSentToCore() throws Exception {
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
