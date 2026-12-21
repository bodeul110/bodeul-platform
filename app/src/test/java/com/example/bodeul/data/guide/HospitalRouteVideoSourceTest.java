package com.example.bodeul.data.guide;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.example.bodeul.domain.model.GuideStep;

import org.junit.Test;

public class HospitalRouteVideoSourceTest {
    @Test public void localFilesNeverSubstituteForAnAssignedOrIncompleteReference() {
        assertTrue(HospitalRouteVideoSource.isUnbound(new GuideStep("HOSPITAL_ROUTE", 2, "", "")));
        for (int fields = 1; fields <= 7; fields++) {
            GuideStep step = new GuideStep("HOSPITAL_ROUTE", 2, "", "",
                    (fields & 1) == 0 ? "" : "route", (fields & 2) == 0 ? "" : "v1",
                    (fields & 4) == 0 ? "" : "안내 데스크를 지나세요.");
            assertFalse(HospitalRouteVideoSource.isUnbound(step));
        }
    }
}
