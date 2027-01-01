package com.example.bodeul.data.coreapi;

import com.example.bodeul.domain.model.ManagerMatchOffer;
import com.example.bodeul.domain.model.ManagerMatchOffer.Result;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class CoreApiManagerMatchClientTest {
    private static final String ID = "20261221-0000-4000-8000-000000000001";

    @Test public void noFilterUsesOriginalEndpointAndOnlySpecifiedBoundsAreSent() throws Exception {
        String base = "/api/appointments/manager-matches";
        assertEquals(base, CoreApiManagerMatchClient.offersPath(null, null, null));
        assertEquals(base + "/filtered?sex=FEMALE&minAge=40",
                CoreApiManagerMatchClient.offersPath("FEMALE", 40, null));
        assertEquals(base + "/filtered?sex=MALE&minAge=20&maxAge=79",
                CoreApiManagerMatchClient.offersPath("MALE", 20, 79));
        assertEquals(base + "/filtered?maxAge=9", CoreApiManagerMatchClient.offersPath(null, null, 9));
        assertEquals(base + "/filtered?minAge=80", CoreApiManagerMatchClient.offersPath(null, 80, null));
    }

    @Test public void invalidGenderOrAgeNeverFallsBackToAll() {
        assertThrows(JSONException.class, () -> CoreApiManagerMatchClient.offersPath("MALE&minAge=30", null, null));
        assertThrows(JSONException.class, () -> CoreApiManagerMatchClient.offersPath("", null, null));
        assertThrows(JSONException.class, () -> CoreApiManagerMatchClient.offersPath(null, 31, 39));
        assertThrows(JSONException.class, () -> CoreApiManagerMatchClient.offersPath(null, 80, 89));
        assertThrows(JSONException.class, () -> CoreApiManagerMatchClient.offersPath(null, 40, 39));
    }

    private JSONObject offer() throws JSONException {
        return new JSONObject().put("id", ID).put("version", 3).put("hospitalName", "검증 병원")
                .put("appointmentAt", "2032-02-29 09:23").put("hospitalAppointmentAt", "2032-02-29 10:10");
    }

    private ManagerMatchOffer read(JSONObject item) throws JSONException {
        return CoreApiManagerMatchClient.parseOffers(new JSONObject().append("offers", item)).get(0);
    }

    @Test public void versionOnlyAndBothTimes() throws Exception {
        ManagerMatchOffer valid = read(offer());
        assertEquals(ID, valid.getId().toString());
        assertEquals("2032-02-29 09:23", valid.getMeetingAt());
        assertEquals("2032-02-29 10:10", valid.getHospitalAt());
        assertEquals("", read(offer().put("hospitalAppointmentAt", JSONObject.NULL)).getHospitalAt());
        JSONObject claim = CoreApiManagerMatchClient.claimBody(valid);
        assertEquals(1, claim.length());
        assertEquals(3L, claim.getLong("version"));
    }

    @Test public void malformedResponsesAreNotEmptyOrClaimable() throws Exception {
        assertThrows(JSONException.class, () -> CoreApiManagerMatchClient.parseOffers(new JSONObject()));
        assertThrows(JSONException.class, () -> CoreApiManagerMatchClient.parseOffers(
                new JSONObject().append("offers", offer()).append("offers", offer())));
        for (Object invalid : new Object[]{"1", 1.5, -1, JSONObject.NULL}) {
            assertThrows(JSONException.class, () -> read(offer().put("version", invalid)));
        }
        assertThrows(JSONException.class, () -> read(offer().put("id", "1-1-1-1-1")));
        assertThrows(JSONException.class, () -> read(offer().put("hospitalName", "   ")));
        assertThrows(JSONException.class, () -> read(offer().put("appointmentAt", "2031-02-29 10:00")));
        assertThrows(JSONException.class, () -> read(offer().put("appointmentAt", "2032-2-029 10:00")));
        assertThrows(JSONException.class, () -> read(offer().put("hospitalAppointmentAt", "2032-02-29 25:00")));
    }

    @Test public void heldDepositNeverOpensTheConfirmedSession() throws Exception {
        var valid = read(offer());
        var receipt = new JSONObject().put("appointmentId", ID).put("sessionId", JSONObject.NULL)
                .put("depositPending", true);
        assertEquals(Result.DEPOSIT_PENDING, CoreApiManagerMatchClient.parseReceipt(valid, receipt));
        assertThrows(JSONException.class, () -> CoreApiManagerMatchClient.parseReceipt(valid,
                receipt.put("depositPending", "true")));
        assertThrows(JSONException.class, () -> CoreApiManagerMatchClient.parseReceipt(valid,
                receipt.put("depositPending", true).put("sessionId", UUID.randomUUID().toString())));
        assertThrows(JSONException.class, () -> CoreApiManagerMatchClient.parseReceipt(valid,
                receipt.put("sessionId", JSONObject.NULL).put("appointmentId", UUID.randomUUID().toString())));
    }

    @Test public void onlyAcceptsAReceiptForThisOfferWithAValidSession() throws Exception {
        var valid = read(offer());
        var receipt = new JSONObject().put("appointmentId", ID).put("sessionId", UUID.randomUUID().toString());
        assertEquals(Result.CONFIRMED, CoreApiManagerMatchClient.parseReceipt(valid, receipt));
        assertThrows(JSONException.class, () -> CoreApiManagerMatchClient.parseReceipt(valid,
                receipt.put("appointmentId", UUID.randomUUID().toString())));
        assertThrows(JSONException.class, () -> CoreApiManagerMatchClient.parseReceipt(valid,
                receipt.put("appointmentId", ID).put("sessionId", "bad")));
    }

    @Test public void rejectionCodesNotArbitraryMessagesDetermineTheResult() throws Exception {
        assertEquals(Result.TAKEN, rejection(409, "match_taken"));
        assertEquals(Result.CHANGED, rejection(409, "appointment_version_conflict"));
        assertEquals(Result.UNAVAILABLE, rejection(409, "match_unavailable"));
        assertEquals(Result.FORBIDDEN, rejection(403, "matching_forbidden"));
        assertThrows(CoreApiAuthenticatedClient.ApiException.class, () -> rejection(403, "other"));
        assertThrows(CoreApiAuthenticatedClient.ApiException.class, () -> rejection(503, "match_taken"));
        assertThrows(CoreApiAuthenticatedClient.ApiException.class, () -> rejection(409, "other"));
    }

    @Test public void releaseOnlyAcceptsTheSameAppointmentReturnedToMatching() throws Exception {
        UUID expected = UUID.fromString(ID);
        var receipt = new JSONObject().put("appointmentId", ID).put("status", "REQUESTED");
        CoreApiManagerMatchClient.verifyRelease(expected, receipt);
        assertThrows(JSONException.class, () -> CoreApiManagerMatchClient.verifyRelease(UUID.randomUUID(), receipt));
        for (String status : new String[]{"CANCELED", "MATCHED", "COMPLETED"}) {
            assertThrows(JSONException.class,
                    () -> CoreApiManagerMatchClient.verifyRelease(expected, receipt.put("status", status)));
        }
    }

    private Result rejection(int status, String code) throws Exception {
        return CoreApiManagerMatchClient.rejection(CoreApiAuthenticatedClient.ApiException.fromResponse(status,
                new JSONObject().put("error", code).put("message", "임의 메시지").toString()));
    }
}
