package com.example.bodeul.ui.report;

import static org.junit.Assert.*;

import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.CompanionSession;
import com.example.bodeul.domain.model.GuardianReportEntry;
import com.example.bodeul.domain.model.SessionReport;
import com.example.bodeul.domain.model.SessionStatus;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;

import org.junit.Test;

public class ReportExportTargetTest {
    private final User patient = new User("firebase", UserRole.PATIENT, "", "", "");
    private final AppointmentRequest request = new AppointmentRequest("request", "owner", "guardian",
            "병원", "진료과", "2026-12-22 10:30", "", "", AppointmentStatus.COMPLETED, "manager");
    private final CompanionSession session = session("request", SessionStatus.COMPLETED);
    private final SessionReport report = report("session", "진료 요약");

    @Test public void readyReportBindsBothIdentitiesAndAllIds() {
        assertEquals(new ReportExportTarget("firebase", "owner", "request", "session", "report"),
                ReportExportTarget.from(patient, entry(session, report)));
    }

    @Test public void readingOrSubmittingIsNotExportPermission() {
        for (UserRole role : new UserRole[]{UserRole.MANAGER, UserRole.GUARDIAN, UserRole.ADMIN}) {
            assertNull(ReportExportTarget.from(new User("firebase", role, "", "", ""), entry(session, report)));
        }
        assertNull(ReportExportTarget.from(null, entry(session, report)));
    }

    @Test public void mismatchedOrMissingDataCannotBeExported() {
        assertNull(ReportExportTarget.from(patient, entry(null, report)));
        assertNull(ReportExportTarget.from(patient, entry(session, null)));
        assertNull(ReportExportTarget.from(patient, entry(session("other", SessionStatus.COMPLETED), report)));
        assertNull(ReportExportTarget.from(patient, entry(session, report("other", "진료 요약"))));
        assertNull(ReportExportTarget.from(patient, entry(session, report("session", "   "))));
    }

    @Test public void completionAndReportReadinessAreIndependent() {
        for (String state : new String[]{"NOT_REQUESTED", "FAILED", "PENDING", ""}) {
            session.applyCompletionState(1L, "일지", state, 1, "", 1L, null);
            assertNull(ReportExportTarget.from(patient, entry(session, report)));
        }
        assertNull(ReportExportTarget.from(patient, entry(session("request", SessionStatus.CARE_ENDED), report)));
        request.setStatus(AppointmentStatus.IN_PROGRESS);
        assertNull(ReportExportTarget.from(patient, entry(session("request", SessionStatus.COMPLETED), report)));
    }

    private GuardianReportEntry entry(CompanionSession value, SessionReport result) {
        return new GuardianReportEntry(request, null, null, value, result, null);
    }

    private CompanionSession session(String id, SessionStatus status) {
        CompanionSession value = new CompanionSession("session", id, "manager", 13, status,
                "", "", "", "", "", true);
        value.applyCompletionState(1L, "일지", "READY", 1, "", 1L, null);
        return value;
    }

    private SessionReport report(String id, String summary) {
        return new SessionReport("report", id, summary, "", "", "", "", "", null, "", "");
    }
}
