package com.example.bodeul.data.coreapi;

import static org.junit.Assert.*;

import org.json.JSONObject;
import org.junit.Test;

public class CoreApiReportExportAccessTest {
    @Test public void requiresBothServerPatientRoleAndOwner() throws Exception {
        JSONObject me = new JSONObject().put("userId", "owner").put("role", "PATIENT");
        assertTrue(CoreApiReportExportAccess.ownsReport("owner", me));
        assertFalse(CoreApiReportExportAccess.ownsReport("other", me));
        assertFalse(CoreApiReportExportAccess.ownsReport("", new JSONObject()));
        assertFalse(CoreApiReportExportAccess.ownsReport("owner", me.put("role", "GUARDIAN")));
        assertFalse(CoreApiReportExportAccess.ownsReport("owner", me.put("role", "MANAGER")));
        assertFalse(CoreApiReportExportAccess.ownsReport("owner", me.put("role", JSONObject.NULL)));
    }
}
