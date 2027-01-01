package com.example.bodeul.data.coreapi;

import org.junit.Test;
import static org.junit.Assert.*;

public class EnrollmentResponseTest {
    @Test public void retryOnlyForMissingServerRole() {
        String missing = "{\"error\":\"role_not_found\"}";
        assertTrue(CoreApiAuthenticatedClient.ApiException.fromResponse(403, missing).needsEnrollment());
        assertFalse(CoreApiAuthenticatedClient.ApiException.fromResponse(401, missing).needsEnrollment());
        assertFalse(CoreApiAuthenticatedClient.ApiException.fromResponse(403, "{\"error\":\"permission_denied\"}").needsEnrollment());
        assertFalse(CoreApiAuthenticatedClient.ApiException.fromResponse(403, "x").needsEnrollment());
        assertFalse(CoreApiAuthenticatedClient.ApiException.fromResponse(503, missing).needsEnrollment());
    }
}
