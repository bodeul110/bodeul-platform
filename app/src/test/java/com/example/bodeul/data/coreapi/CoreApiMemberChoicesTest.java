package com.example.bodeul.data.coreapi;

import com.example.bodeul.domain.model.MemberChoices.Field;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public class CoreApiMemberChoicesTest {
    @Test public void pendingWithdrawalOnlyAllowsCancel() throws Exception {
        var value = new JSONObject("{\"revision\":2,\"collection\":false,\"promotions\":false,\"withdrawalRequested\":true}");
        var parsed = CoreApiMemberChoices.parse(value);
        assertTrue(parsed.enabled(Field.WITHDRAWAL));
        assertFalse(parsed.canChange(Field.COLLECTION));
        assertTrue(parsed.canChange(Field.WITHDRAWAL));
        value.put("promotions", true);
        assertThrows(IllegalArgumentException.class, () -> CoreApiMemberChoices.parse(value));
        value.put("promotions", "true");
        assertThrows(JSONException.class, () -> CoreApiMemberChoices.parse(value));
    }

    @Test public void withdrawnOptionsRemainOffAfterCancellation() throws Exception {
        var parsed = CoreApiMemberChoices.parse(new JSONObject(
                "{\"revision\":3,\"collection\":false,\"promotions\":false,\"withdrawalRequested\":false}"));
        assertFalse(parsed.enabled(Field.COLLECTION));
        assertFalse(parsed.enabled(Field.PROMOTIONS));
        assertTrue(parsed.canChange(Field.PROMOTIONS));
        assertEquals(3, parsed.revision());
    }

    @Test public void readinessIsNeverADeletionOrFinalDecision() throws Exception {
        var response = new JSONObject("{\"readOnly\":true,\"deletionExecuted\":false,\"decision\":\"NOT_EVALUATED\","
                + "\"complete\":false,\"observationCodes\":[\"ACTIVE_SESSION_PRESENT\"],\"blockerCodes\":[]}");
        var impact = CoreApiMemberChoices.impact(response);
        assertTrue(impact.ongoing());
        assertTrue(impact.incomplete());
        response.put("decision", "DELETE");
        assertThrows(JSONException.class, () -> CoreApiMemberChoices.impact(response));
    }
}
