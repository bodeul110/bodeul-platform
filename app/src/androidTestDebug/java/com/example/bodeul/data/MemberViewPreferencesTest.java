package com.example.bodeul.data;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.BookingHospitalOption;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class MemberViewPreferencesTest {
    private final SharedPreferences isolated = InstrumentationRegistry.getInstrumentation().getTargetContext()
            .getSharedPreferences("view_preferences_test", Context.MODE_PRIVATE);
    private final MemberViewPreferences patient = new MemberViewPreferences(isolated, "patient");
    private final MemberViewPreferences guardian = new MemberViewPreferences(isolated, "guardian");

    @After public void clean() { isolated.edit().clear().apply(); }

    @Test public void onlyLastFiveDistinctSelectionsAreSavedWithoutDepartment() {
        for (int i = 0; i < 7; i++) {
            patient.remember(new BookingHospitalOption("병원" + i, List.of("이전진료과"), 37, 127, "주소"));
        }
        patient.remember(new BookingHospitalOption("병원4", List.of(), 37, 127, "새 주소"));
        var recent = patient.recent(List.of(new BookingHospitalOption("병원4", List.of("현재진료과"))));
        assertEquals(5, recent.size());
        assertEquals("병원4", recent.get(0).getHospitalName());
        assertEquals(List.of("현재진료과"), recent.get(0).getDepartmentNames());
        assertEquals("병원6", recent.get(1).getHospitalName());
        assertTrue(recent.get(1).getDepartmentNames().isEmpty());
        assertFalse(isolated.getAll().toString().contains("이전진료과"));
        assertEquals("새 주소", patient.address("병원4", 37, 127));
        assertEquals("", patient.address("병원4", 37, 128));
        assertTrue(guardian.recent(List.of()).isEmpty());
        guardian.clearRecent();
        assertEquals(5, patient.recent(List.of()).size());
        patient.clearRecent();
        assertTrue(patient.recent(List.of()).isEmpty());
    }

    @Test public void ignoresStaleFutureOrMalformedDataAndNoAccount() throws Exception {
        long now = System.currentTimeMillis();
        JSONArray rows = new JSONArray();
        for (long at : new long[]{now - 7L * 86400000, now + 30000}) {
            rows.put(new JSONObject().put("name", "병원").put("lat", 37).put("lon", 127).put("at", at));
        }
        rows.put(new JSONObject().put("name", "병원").put("lat", 0).put("lon", 127).put("at", now));
        rows.put("손상");
        isolated.edit().putString("recent:patient", rows.toString()).apply();
        assertTrue(patient.recent(List.of()).isEmpty());
        assertEquals("[]", isolated.getString("recent:patient", ""));
        isolated.edit().putString("recent:patient", "[").apply();
        assertTrue(patient.recent(List.of()).isEmpty());
        assertFalse(isolated.contains("recent:patient"));
        new MemberViewPreferences(isolated, "").remember(new BookingHospitalOption("병원", List.of(), 37, 127));
        assertFalse(isolated.contains("recent:"));
    }

    @Test public void hideAffectsOnlyCancelledRowOfThatAccount() {
        var row = booking(AppointmentStatus.CANCELED);
        assertFalse(patient.hideCancelled(booking(AppointmentStatus.COMPLETED)));
        assertFalse(patient.hideCancelled(booking(AppointmentStatus.MATCHED)));
        assertTrue(patient.hideCancelled(row));
        assertTrue(new MemberViewPreferences(isolated, "patient").cancelledHidden(row));
        assertFalse(guardian.cancelledHidden(row));
        assertFalse(patient.cancelledHidden(booking(AppointmentStatus.REQUESTED)));
        assertFalse(new MemberViewPreferences(isolated, "").hideCancelled(row));
    }

    private AppointmentRequest booking(AppointmentStatus status) {
        return new AppointmentRequest("id", "patient", "guardian", "병원", "", "", "", "", status, "manager");
    }
}
