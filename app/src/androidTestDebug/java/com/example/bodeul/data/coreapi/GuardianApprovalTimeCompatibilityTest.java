package com.example.bodeul.data.coreapi;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.example.bodeul.domain.model.GuardianBookingApproval;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.time.Instant;

@RunWith(AndroidJUnit4.class)
public class GuardianApprovalTimeCompatibilityTest {
    @Test public void approvalIncludesStartButExcludesExpiryWithSubmillisecondPrecision() throws JSONException {
        String start = "2027-01-01T00:00:00.123456Z";
        String end = "2027-01-01T00:00:00.123457Z";
        GuardianBookingApproval approval = CoreApiGuardianBookingRepository.parseApproval(new JSONObject()
                .put("policyVersion", GuardianBookingApproval.POLICY_VERSION)
                .put("version", 1L).put("active", true)
                .put("grantId", "00000000-0000-4000-8000-000000000001")
                .put("grantedAt", start).put("expiresAt", "2027-01-01T09:00:00.123457+09:00")
                .put("revokedAt", JSONObject.NULL));
        assertFalse(approval.canCreateAt(Instant.parse(start).minusNanos(1)));
        assertTrue(approval.canCreateAt(Instant.parse(start)));
        assertTrue(approval.canCreateAt(Instant.parse(end).minusNanos(1)));
        assertFalse(approval.canCreateAt(Instant.parse(end)));
    }

    @Test(expected = JSONException.class)
    public void malformedApprovalTimeFailsClosed() throws JSONException {
        CoreApiGuardianBookingRepository.instant(new JSONObject().put("expiresAt", "2027-01-01T09:00:00"), "expiresAt");
    }
}
