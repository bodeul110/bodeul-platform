package com.example.bodeul.domain.model;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AppointmentNoticeTest {
    @Test public void deadlineIsExclusiveAndOnlyForPatientsInPreview() {
        var due = new AppointmentNotice("id", AppointmentNotice.Kind.PREVIEW_DEPOSIT_DUE, 100, 10, 80);
        assertTrue(due.visibleTo(UserRole.PATIENT, 79, true));
        assertFalse(due.visibleTo(UserRole.PATIENT, 80, true));
        assertFalse(due.visibleTo(UserRole.PATIENT, 79, false));
        for (UserRole role : new UserRole[]{UserRole.MANAGER, UserRole.GUARDIAN, UserRole.ADMIN, null}) {
            assertFalse(due.visibleTo(role, 79, true));
        }
        var match = new AppointmentNotice("id", AppointmentNotice.Kind.MATCHED, 100, 10, 0);
        assertTrue(match.visibleTo(UserRole.MANAGER, 100, false));
        assertTrue(match.visibleTo(UserRole.GUARDIAN, 100, false));
        assertFalse(match.visibleTo(UserRole.ADMIN, 100, true));
    }
}
