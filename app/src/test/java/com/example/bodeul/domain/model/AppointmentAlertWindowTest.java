package com.example.bodeul.domain.model;

import java.util.List;
import org.junit.Test;
import static com.example.bodeul.domain.model.AppointmentAlertWindow.plan;
import static com.example.bodeul.domain.model.AppointmentNotice.Kind.*;
import static org.junit.Assert.*;

public class AppointmentAlertWindowTest {
    private final long now = 2_000_000L;
    private final AppointmentNotice matched = new AppointmentNotice("qa", MATCHED, now + 60_000, now - 1000, 0);
    private final AppointmentAlertWindow.Plan quiet = new AppointmentAlertWindow.Plan(false, false, false, Long.MAX_VALUE);

    @Test public void matchThenDueOnlyOnceEach() {
        assertEquals(new AppointmentAlertWindow.Plan(true, false, false, now + 60_000),
                plan(List.of(matched), 0, now));
        assertFalse(plan(List.of(matched), now, now + 1).match());
        assertTrue(plan(List.of(matched), now, now + 60_000).reminder());
        assertEquals(quiet, plan(List.of(matched), now + 60_000, now + 61_000));
        assertEquals(quiet, plan(List.of(matched), now, now + 360_000));
    }

    @Test public void historyDoesNotReviveAReleasedOrStartedAssignment() {
        var past = new AppointmentNotice("qa", MATCH_HISTORY, now, now - 3000, 0);
        assertEquals(quiet, plan(List.of(past), 0, now));
        var released = new AppointmentNotice("qa", RELEASED, now, now - 200, 0);
        assertEquals(new AppointmentAlertWindow.Plan(true, false, false, Long.MAX_VALUE),
                plan(List.of(released, past), 0, now));
        var started = new AppointmentNotice("qa", STARTED, now, now - 100, 0);
        assertEquals(new AppointmentAlertWindow.Plan(false, false, true, Long.MAX_VALUE),
                plan(List.of(started, released, past), 0, now));
    }

    @Test public void expiredDepositCannotOpenAStalePaymentReminder() {
        var due = new AppointmentNotice("qa", PREVIEW_DEPOSIT_DUE, now + 100_000, now - 500, now + 1000);
        assertTrue(plan(List.of(due), 0, now).match());
        assertEquals(now + 1000, plan(List.of(due), 0, now).nextCheckAt());
        assertEquals(quiet, plan(List.of(due), 0, now + 1000));
        var expired = new AppointmentNotice("qa", PREVIEW_DEPOSIT_EXPIRED, now + 100_000, now + 1000, 0);
        assertTrue(plan(List.of(expired), now, now + 1001).match());
        assertFalse(expired.visibleTo(UserRole.GUARDIAN, now, true));
        assertFalse(expired.visibleTo(UserRole.PATIENT, now, false));
    }

    @Test public void recentBackgroundUpdateCanBeRecoveredButNotAfterLongAbsence() {
        var completed = new AppointmentNotice("qa", PREVIEW_SETTLED, now, now - 600_000, 0);
        assertTrue(plan(List.of(completed), now - 900_000, now).progress());
        assertEquals(quiet, plan(List.of(completed), 0, now));
        assertEquals(quiet, plan(List.of(completed), now, now + 60_000));
        assertTrue(completed.visibleTo(UserRole.MANAGER, now, true));
        assertFalse(completed.visibleTo(UserRole.PATIENT, now, true));
    }
}
