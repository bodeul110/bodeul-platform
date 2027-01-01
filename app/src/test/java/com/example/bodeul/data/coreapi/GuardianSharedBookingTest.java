package com.example.bodeul.data.coreapi;

import static com.example.bodeul.data.coreapi.CoreApiGuardianReportRepository.canReadRealtime;
import static com.example.bodeul.data.coreapi.CoreApiGuardianReportRepository.canReadReport;
import static com.example.bodeul.data.coreapi.CoreApiGuardianSharingConsentRepository.isMissingConsent;
import static org.junit.Assert.*;

import com.example.bodeul.domain.model.GuardianSharingConsent;
import com.example.bodeul.domain.model.SessionStatus;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import java.util.List;

public class GuardianSharedBookingTest {
    @Test public void reportDoesNotRequireChatOrLocation() throws Exception {
        GuardianSharingConsent grant = consent(true, false, "APPOINTMENT", "REPORT");
        assertFalse(canReadRealtime(grant, false));
        assertTrue(canReadReport(grant, SessionStatus.COMPLETED));
        assertFalse(canReadReport(grant, SessionStatus.CARE_ENDED));
    }

    @Test public void appointmentAndAttachmentsAreNotRealtimeOrReportGrants() throws Exception {
        GuardianSharingConsent grant = consent(true, true, "APPOINTMENT", "ATTACHMENT");
        assertFalse(canReadRealtime(grant, true));
        assertFalse(canReadReport(grant, SessionStatus.COMPLETED));
    }

    @Test public void realtimeRespectsChatAndLocationSwitchIndependently() throws Exception {
        assertTrue(canReadRealtime(consent(true, false, "APPOINTMENT", "CHAT"), false));
        assertTrue(canReadRealtime(consent(true, true, "APPOINTMENT", "LOCATION"), true));
        assertFalse(canReadRealtime(consent(true, false, "APPOINTMENT", "LOCATION"), true));
        assertFalse(canReadRealtime(consent(true, true, "APPOINTMENT", "LOCATION"), false));
        assertFalse(canReadReport(consent(true, true, "APPOINTMENT", "CHAT"), SessionStatus.COMPLETED));
    }

    @Test public void losingAppointmentScopeAlsoStopsItsOptionalReads() throws Exception {
        var narrow = consent(true, true, "CHAT", "LOCATION", "REPORT");
        assertFalse(CoreApiGuardianReportRepository.canReadAppointment(narrow));
        assertFalse(canReadRealtime(narrow, true));
        assertFalse(canReadReport(narrow, SessionStatus.COMPLETED));
    }

    @Test public void revokedOrMissingConsentCannotReuseOldScopes() throws Exception {
        GuardianSharingConsent revoked = consent(false, true, "APPOINTMENT", "CHAT", "REPORT", "LOCATION");
        assertFalse(canReadRealtime(revoked, true));
        assertFalse(canReadReport(revoked, SessionStatus.COMPLETED));
        assertFalse(canReadRealtime(null, true));
        assertFalse(canReadReport(null, SessionStatus.COMPLETED));
    }

    @Test public void missingConsentIsNotTheSameAsMissingAppointmentOrFailedLookup() {
        String missing = "{\"error\":\"guardian_sharing_consent_not_found\"}";
        var absent = CoreApiAuthenticatedClient.ApiException.fromResponse(404, missing);
        assertTrue(isMissingConsent("GET", absent));
        assertFalse(isMissingConsent("DELETE", absent));
        assertFalse(isMissingConsent("PUT", absent));
        assertFalse(isMissingConsent("GET", CoreApiAuthenticatedClient.ApiException.fromResponse(403, missing)));
        assertFalse(isMissingConsent("GET", CoreApiAuthenticatedClient.ApiException.fromResponse(
                404, "{\"error\":\"appointment_not_found\"}")));
        assertFalse(isMissingConsent("GET", CoreApiAuthenticatedClient.ApiException.fromResponse(404, "")));
    }

    @Test public void emptyCombinedChannelIsValidButMissingChannelIsNot() throws Exception {
        var partial = CoreApiCompanionSessionClient.parseRealtime(new JSONObject().put("realtimeTopic", ""));
        assertEquals("", partial.getRealtimeTopic());
        assertThrows(JSONException.class, () -> CoreApiCompanionSessionClient.parseRealtime(new JSONObject()));
        assertThrows(JSONException.class, () -> CoreApiCompanionSessionClient.parseRealtime(
                new JSONObject().put("realtimeTopic", JSONObject.NULL)));
    }

    @Test public void onlyOneFreshMatchingSessionCanBeRead() throws Exception {
        var current = session("one", "current");
        var other = session("two", "other");
        assertSame(current, CoreApiGuardianReportRepository.findSession(List.of(other, current), "current"));
        assertNull(CoreApiGuardianReportRepository.findSession(List.of(other), "current"));
        assertThrows(JSONException.class, () -> CoreApiGuardianReportRepository.findSession(
                List.of(current, session("three", "current")), "current"));
    }

    private static GuardianSharingConsent consent(boolean active, boolean location, String... scopes)
            throws JSONException {
        return CoreApiGuardianSharingConsentRepository.parse(new JSONObject()
                .put("active", active).put("scopes", new JSONArray(List.of(scopes)))
                .put("locationSharingAvailable", location));
    }

    private static CoreApiCompanionSessionClient.SessionSnapshot session(String id, String booking)
            throws JSONException {
        return CoreApiCompanionSessionClient.parseSessionSnapshot(new JSONObject()
                .put("id", id).put("appointmentRequestId", booking).put("managerUserId", "manager")
                .put("currentStatus", "COMPLETED").put("currentStepOrder", 12)
                .put("totalStepCount", 13).put("version", 2));
    }
}
