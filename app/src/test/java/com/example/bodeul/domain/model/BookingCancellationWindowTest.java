package com.example.bodeul.domain.model;

import java.time.LocalDate;
import org.junit.Test;
import static com.example.bodeul.domain.model.AppointmentStatus.*;
import static org.junit.Assert.*;

public class BookingCancellationWindowTest {
    @Test public void matchedCutoffIsBasedOnMeetingDateNotHoursOrConsultation() {
        LocalDate today = LocalDate.of(2028, 2, 27);
        assertTrue(BookingCancellation.withinWindow(MATCHED, "2028-03-01 00:00", today));
        assertFalse(BookingCancellation.withinWindow(MATCHED, "2028-02-29 23:59", today));
        assertFalse(BookingCancellation.withinWindow(MATCHED, "2028-02-27 10:15", today));
        assertFalse(BookingCancellation.withinWindow(MATCHED, "2028-02-30 10:15", today));
        assertFalse(BookingCancellation.withinWindow(MATCHED, null, today));
        assertFalse(BookingCancellation.withinWindow(IN_PROGRESS, "2028-03-02 12:00", today));
        assertTrue(BookingCancellation.withinWindow(REQUESTED, "", today));
    }
}
