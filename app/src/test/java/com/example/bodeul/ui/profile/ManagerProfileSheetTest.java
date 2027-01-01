package com.example.bodeul.ui.profile;

import static org.junit.Assert.*;

import org.junit.Test;

public class ManagerProfileSheetTest {
    @Test public void gaugeStartsEmptyAndStaysMonotonicAcrossDesignAnchor() {
        assertEquals(0f, ManagerProfileSheet.gaugeWeight(null), 0f);
        assertEquals(0f, ManagerProfileSheet.gaugeWeight(Double.NaN), 0f);
        assertEquals(0f, ManagerProfileSheet.gaugeWeight(0d), 0f);
        assertEquals(0.7692f, ManagerProfileSheet.gaugeWeight(36.5), 0.0001f);
        assertEquals(1f, ManagerProfileSheet.gaugeWeight(99.9), 0f);
        float previous = 0;
        for (int tenths = 1; tenths <= 999; tenths++) {
            float current = ManagerProfileSheet.gaugeWeight(tenths / 10d);
            assertTrue(current > previous);
            previous = current;
        }
    }

    @Test public void unknownOrInvalidJoinedDateIsNotInvented() {
        assertNull(ManagerProfileSheet.joinedDate(null));
        assertNull(ManagerProfileSheet.joinedDate(""));
        assertNull(ManagerProfileSheet.joinedDate("2026-02-29"));
        assertNull(ManagerProfileSheet.joinedDate("2026-05-03invalid"));
        assertEquals("26.05.03", ManagerProfileSheet.joinedDate("2026-05-03"));
    }
}
