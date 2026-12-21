package com.example.bodeul.ui.manager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertTrue;

import com.example.bodeul.domain.model.ManagerMatchOffer;

import org.junit.Test;

import java.util.List;
import java.util.UUID;

public class ManagerMatchScheduleTest {
    @Test public void filtersAndCountsComeFromMeetingTimeNotNextDayHospitalTime() {
        var first = new ManagerMatchOffer(UUID.randomUUID(), 4, "검증병원", "2032-02-29 23:43", "2032-03-01 00:48");
        var second = new ManagerMatchOffer(UUID.randomUUID(), 0, "합성병원", "2032-03-01 12:05", "");
        var schedule = new ManagerMatchSchedule(List.of(first, second));
        assertEquals(1, schedule.count("2032-02-29"));
        assertEquals(1, schedule.count("2032-03-01"));
        assertEquals(0, schedule.count("2032-03-02"));
        assertEquals(List.of(first), schedule.select("2032-02-29", "23:43"));
        assertTrue(schedule.select("2032-03-01", "23:43").isEmpty());
        assertEquals(List.of(first, second), schedule.select(null, null));
        assertEquals(List.of(second), schedule.select(null, "12:05"));
        assertArrayEquals(new String[]{"00", "05", "10", "15", "17", "20", "25", "30", "35", "40", "43", "45", "50", "55"},
                schedule.minuteOptions("12:17"));
    }

    @Test public void noonAndMidnightRemainDistinctInKorea() {
        assertEquals("00:01", ManagerMatchSchedule.clock(0, 12, "01"));
        assertEquals("12:01", ManagerMatchSchedule.clock(1, 12, "01"));
        assertEquals("23:59", ManagerMatchSchedule.clock(1, 11, "59"));
        assertEquals("03.01(월) 오전 12:01", ManagerMatchSchedule.display("2032-03-01 00:01", "MM.dd(E) a hh:mm"));
        assertEquals("2032-02-01", ManagerMatchSchedule.day(ManagerMatchSchedule.month("2032-02-29")));
    }
}
