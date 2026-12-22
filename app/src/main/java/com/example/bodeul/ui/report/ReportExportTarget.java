package com.example.bodeul.ui.report;

import androidx.annotation.Nullable;

import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.CompanionSession;
import com.example.bodeul.domain.model.GuardianReportEntry;
import com.example.bodeul.domain.model.SessionReport;
import com.example.bodeul.domain.model.SessionStatus;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;

/** 문서 선택 전후에 같은 대상인지 비교한다. 원문은 보관하거나 Intent로 전달하지 않는다. */
record ReportExportTarget(String uid, String patientId, String requestId, String sessionId, String reportId) {
    @Nullable static ReportExportTarget from(User user, GuardianReportEntry entry) {
        if (user == null || user.getRole() != UserRole.PATIENT || missing(user.getId()) || entry == null) {
            return null;
        }
        AppointmentRequest request = entry.getAppointmentRequest();
        CompanionSession session = entry.getSession();
        SessionReport report = entry.getSessionReport();
        if (request == null || session == null || report == null
                || missing(request.getPatientUserId()) || missing(request.getId())
                || missing(session.getId()) || missing(report.getId())
                || !request.getId().equals(session.getAppointmentRequestId())
                || !session.getId().equals(report.getSessionId())
                || request.getStatus() != AppointmentStatus.COMPLETED
                || session.getStatus() != SessionStatus.COMPLETED
                || !"READY".equals(session.getReportGenerationStatus())
                || !GuardianFinalReportPolicy.hasReportContent(report)) {
            return null;
        }
        return new ReportExportTarget(user.getId(), request.getPatientUserId(),
                request.getId(), session.getId(), report.getId());
    }

    private static boolean missing(String value) {
        return value == null || value.trim().isEmpty();
    }
}
