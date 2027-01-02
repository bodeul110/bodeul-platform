package com.example.bodeul.data;

import static org.junit.Assert.*;

import com.example.bodeul.domain.model.BookingHospitalSelection;
import com.example.bodeul.domain.model.BookingPlace;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.time.Instant;

public class PharmacyHoursTest {
    private static final long MONDAY = Instant.parse("2026-12-20T15:00:00Z").toEpochMilli();
    private static final String ROW = "서울 약국\t37.5\t127.0\t09001800\t20000200\t-\t-\t-\t-\t-\t10001400\n";
    private final BookingHospitalSelection center = new BookingHospitalSelection("병원", "내과", 37.5, 127);
    private final BookingPlace pharmacy = new BookingPlace(center, "서울약국", "", 37.5, 127, 5000);

    private PharmacyHours data(String rows) throws IOException {
        return new PharmacyHours(new BufferedReader(new StringReader(MONDAY + "\n" + rows)));
    }

    @Test public void usesSeoulWeekdayWithExclusiveClosingAndSeparateHoliday() throws IOException {
        PharmacyHours schedule = data(ROW);
        assertFalse(schedule.at(pharmacy, MONDAY + 9 * 3600000 - 1).within());
        PharmacyHours.Window open = schedule.at(pharmacy, MONDAY + 9 * 3600000);
        assertEquals(0, open.weekday());
        assertTrue(open.within());
        assertEquals("09:00~18:00", open.interval());
        assertEquals("10:00~14:00", open.holiday());
        assertFalse(schedule.at(pharmacy, MONDAY + 18 * 3600000).within());
    }

    @Test public void overnightHoursBelongToPreviousDayUntilClosing() throws IOException {
        PharmacyHours schedule = data(ROW);
        assertFalse(schedule.at(pharmacy, MONDAY + 25 * 3600000).within());
        assertTrue(schedule.at(pharmacy, MONDAY + 47 * 3600000).within());
        PharmacyHours.Window late = schedule.at(pharmacy, MONDAY + 49 * 3600000);
        assertTrue(late.within());
        assertEquals(1, late.weekday());
        assertNull(schedule.at(pharmacy, MONDAY + 50 * 3600000));
    }

    @Test public void staleMissingDistantOrAmbiguousScheduleNeverClaimsOpening() throws IOException {
        assertNull(data(ROW + ROW).at(pharmacy, MONDAY));
        assertNull(data(ROW).at(pharmacy, MONDAY - 1));
        assertNull(data(ROW).at(pharmacy, MONDAY + 46L * 86400000));
        assertNull(data(ROW).at(pharmacy, MONDAY + 3L * 86400000));
        assertNull(data(ROW).at(new BookingPlace(center, "서울약국", "", 37.501, 127, 5000), MONDAY));
        assertNull(data(ROW).at(new BookingPlace(center, "다른약국", "", 37.5, 127, 5000), MONDAY));
    }
}
