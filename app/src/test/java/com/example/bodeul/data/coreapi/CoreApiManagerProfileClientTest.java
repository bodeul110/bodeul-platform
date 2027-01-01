package com.example.bodeul.data.coreapi;

import com.example.bodeul.domain.model.ManagerPublicProfile;
import com.example.bodeul.domain.model.UserRole;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import static com.example.bodeul.data.coreapi.CoreApiManagerProfileClient.parse;
import static org.junit.Assert.*;

public class CoreApiManagerProfileClientTest {
    private JSONObject profile() throws JSONException {
        return new JSONObject().put("displayName", "검수").put("joinedOn", "2024-02-29")
                .put("introduction", "함께 걷겠습니다.").append("badges", "병원 동행 매니저")
                .put("temperature", 37.2).put("version", 5L).put("completedCount", 8)
                .put("photoUrl", "https://example.invalid/document");
    }

    @Test public void ownIncludesCountersButNoPrivateDocumentOrLogging() throws Exception {
        ManagerPublicProfile own = parse(profile(), UserRole.MANAGER);
        assertEquals("2024-02-29", own.joinedAt());
        assertEquals(37.2, own.temperature(), 0.001);
        assertEquals(Integer.valueOf(8), own.completedCount());
        assertEquals(5L, own.version());
        assertEquals("", own.photoUrl());
        assertFalse(own.toString().contains(own.introduction()));
        assertThrows(UnsupportedOperationException.class, () -> own.badges().clear());
    }

    @Test public void viewerCannotUsePrivateProfileFields() throws Exception {
        var patient = parse(profile(), UserRole.PATIENT);
        assertEquals("검수", patient.name());
        assertNull(patient.completedCount());
        assertEquals(0, patient.version());
        var guardian = parse(profile().put("joinedOn", JSONObject.NULL), UserRole.GUARDIAN);
        assertEquals("", guardian.name());
        assertEquals("", guardian.joinedAt());
        assertNull(guardian.completedCount());
        assertThrows(JSONException.class, () -> parse(profile(), null));
    }

    @Test public void missingOrMalformedValuesDoNotBecomeSampleValues() {
        assertThrows(JSONException.class, () -> parse(profile().put("temperature", JSONObject.NULL), UserRole.MANAGER));
        assertThrows(JSONException.class, () -> parse(profile().put("temperature", 100), UserRole.PATIENT));
        assertThrows(JSONException.class, () -> parse(profile().put("temperature", "36.5"), UserRole.PATIENT));
        assertThrows(JSONException.class, () -> parse(profile().put("joinedOn", "2025-02-29"), UserRole.PATIENT));
        assertThrows(JSONException.class, () -> parse(profile().put("completedCount", -1), UserRole.MANAGER));
        assertThrows(JSONException.class, () -> parse(profile().put("version", 1.5), UserRole.MANAGER));
        assertThrows(JSONException.class, () -> parse(profile().put("version", -1), UserRole.MANAGER));
    }

    @Test public void onlyIntroAndVersionMayBeEdited() throws Exception {
        String message = "가".repeat(149) + "\uD83D\uDE42";
        JSONObject body = CoreApiManagerProfileClient.editBody(message, 0);
        assertEquals(2, body.length());
        assertEquals(0, body.getLong("version"));
        assertEquals(message, body.getString("introduction"));
        assertEquals(message, parse(profile().put("introduction", message), UserRole.MANAGER).introduction());
        assertEquals("", CoreApiManagerProfileClient.editBody(" ", 1).getString("introduction"));
        assertThrows(JSONException.class, () -> CoreApiManagerProfileClient.editBody(message + "나", 1));
        assertThrows(JSONException.class, () -> CoreApiManagerProfileClient.editBody(null, 1));
        assertThrows(JSONException.class, () -> CoreApiManagerProfileClient.editBody("", -1));
    }

    @Test public void assignedIsOnlyAddressableByFullAppointmentUuid() throws Exception {
        String id = "20270101-0000-4000-8000-000000000001";
        assertEquals("/api/appointments/" + id + "/manager-profile", CoreApiManagerProfileClient.assignedPath(id));
        assertThrows(JSONException.class, () -> CoreApiManagerProfileClient.assignedPath("1-2-3-4-5"));
        assertThrows(JSONException.class, () -> CoreApiManagerProfileClient.assignedPath(id + "?other=1"));
    }
}
