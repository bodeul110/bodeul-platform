package com.example.bodeul.ui.chat;

import android.content.Context;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.CompanionSession;
import com.example.bodeul.domain.model.HospitalGuide;
import com.example.bodeul.domain.model.SessionReport;
import com.example.bodeul.domain.model.SessionStatus;
import com.example.bodeul.ui.booking.ClientGuideProgress;
import com.example.bodeul.ui.manager.GuideDisplayGroups;
import com.example.bodeul.ui.report.GuardianFinalReportPolicy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 대화에는 진행 사실만 투영한다. 원문·첨부는 카드를 연 시점에 다시 인가한다. */
record ChatMilestones(String sessionId, String intro, List<Card> steps, String outro, boolean finalReady, long endedAt) {
    static final int FINAL = 10;
    record Card(int group, String title, String description) {}

    static List<Integer> finished(AppointmentRequest request, CompanionSession session, HospitalGuide guide) {
        if (!valid(request, session) || guide == null) return Collections.emptyList();
        SessionStatus status = session.getStatus() != SessionStatus.COMPLETED && session.getCareEndedAtMillis() > 0
                ? SessionStatus.CARE_ENDED : session.getStatus();
        List<Integer> result = new ArrayList<>();
        for (ClientGuideProgress.Row row : ClientGuideProgress.rows(guide.getSteps(),
                session.getCurrentStepCode(), session.getCurrentStepOrder(), status)) {
            boolean returned = row.group == 9 && session.getCareEndedAtMillis() > 0;
            if (row.group >= 1 && row.group <= 9 && (returned || row.state == ClientGuideProgress.State.DONE)) {
                result.add(row.group);
            }
        }
        return result;
    }

    private static boolean valid(AppointmentRequest request, CompanionSession session) {
        return request != null && session != null && request.getId() != null && !request.getId().isEmpty()
                && request.getId().equals(session.getAppointmentRequestId())
                && session.getId() != null && !session.getId().isEmpty() && session.getStatus() != null
                && session.getStatus() != SessionStatus.CANCELED && (request.getStatus() == AppointmentStatus.MATCHED
                || request.getStatus() == AppointmentStatus.IN_PROGRESS || request.getStatus() == AppointmentStatus.COMPLETED);
    }

    static ChatMilestones create(Context c, String other, AppointmentRequest request, CompanionSession session,
                                 HospitalGuide guide, SessionReport report, boolean manager) {
        if (!valid(request, session)) return new ChatMilestones("", "", Collections.emptyList(), "", false, 0);
        List<Card> cards = new ArrayList<>();
        String[] descriptions = c.getResources().getStringArray(R.array.chat_milestone_details);
        for (int group : finished(request, session, guide)) {
            String title = c.getString(GuideDisplayGroups.title(group));
            if (group != 8 && group != 9) title = c.getString(R.string.chat_milestone_done, title);
            String body = switch (group) {
                case 1, 9 -> request.getMeetingPlace();
                case 2 -> request.getHospitalName();
                default -> "";
            };
            cards.add(new Card(group, title, body == null || body.trim().isEmpty() ? descriptions[group - 1] : body));
        }
        boolean completed = request.getStatus() == AppointmentStatus.COMPLETED
                && session.getStatus() == SessionStatus.COMPLETED;
        boolean finalReady = completed && !manager && GuardianFinalReportPolicy.hasReportContent(report)
                && session.getId().equals(report.getSessionId());
        if (finalReady) cards.add(new Card(FINAL, c.getString(R.string.chat_milestone_report),
                c.getString(R.string.chat_milestone_report_info)));
        return new ChatMilestones(session.getId(), c.getString(R.string.chat_opened, other),
                Collections.unmodifiableList(cards), completed ? c.getString(R.string.chat_completed, other) : "",
                finalReady, session.getCareEndedAtMillis());
    }
}
