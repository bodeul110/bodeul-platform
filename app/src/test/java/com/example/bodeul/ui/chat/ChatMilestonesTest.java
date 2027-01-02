package com.example.bodeul.ui.chat;

import static org.junit.Assert.*;

import com.example.bodeul.data.CompanionSessionArtifactUploadPolicy;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.CompanionSession;
import com.example.bodeul.domain.model.CompanionSessionArtifact;
import com.example.bodeul.domain.model.SessionStepNotes;
import com.example.bodeul.domain.model.GuideStep;
import com.example.bodeul.domain.model.HospitalGuide;
import com.example.bodeul.domain.model.SessionStatus;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class ChatMilestonesTest {
    private final AppointmentRequest request = new AppointmentRequest("a", "patient", "guardian", "병원",
            "", "", "", "", AppointmentStatus.IN_PROGRESS, "manager");
    private final CompanionSession session = new CompanionSession("s", "a", "manager", 1,
            SessionStatus.MEETING, "", "", "", "", "", false);

    private HospitalGuide guide() {
        String[] codes = {"MEETING_CONFIRMATION", "HOSPITAL_ROUTE", "RECEPTION_QUEUE", "VITALS_CHECK",
                "PRE_CONSULTATION", "CONSULTATION_SUPPORT", "CONSULTATION_SUMMARY", "PAYMENT_EVIDENCE",
                "PHARMACY_ROUTE", "PRESCRIPTION_DOCUMENTS", "MEDICATION_CONFIRMATION", "CARE_COMPLETION",
                "MANAGER_JOURNAL"};
        List<GuideStep> steps = new ArrayList<>();
        for (String code : codes) steps.add(new GuideStep(code, steps.size() + 1, "단계", ""));
        return new HospitalGuide("h", "병원", "내과", steps);
    }

    @Test public void waitsForWholeGroupAndNeverProjectsPrivateJournal() {
        var guide = guide();
        assertTrue(ChatMilestones.finished(request, session, guide).isEmpty());
        session.setCurrentStepCode("CONSULTATION_SUMMARY");
        assertEquals(List.of(1, 2, 3, 4, 5), ChatMilestones.finished(request, session, guide));
        session.setCurrentStepCode("MEDICATION_CONFIRMATION");
        assertEquals(List.of(1, 2, 3, 4, 5, 6, 7), ChatMilestones.finished(request, session, guide));
        session.setStatus(SessionStatus.PAYMENT);
        session.setCurrentStepCode("CARE_COMPLETION");
        assertEquals(8, ChatMilestones.finished(request, session, guide).size());
        session.applyCompletionState(1000, "비공개", "", 0, "", 0, List.of());
        assertEquals(List.of(1, 2, 3, 4, 5, 6, 7, 8, 9), ChatMilestones.finished(request, session, guide));
        session.setStatus(SessionStatus.COMPLETED);
        assertEquals(9, ChatMilestones.finished(request, session, guide).size());
    }

    @Test public void cancelledUnrelatedOrMissingDetailHasNoCards() {
        session.setStatus(SessionStatus.COMPLETED);
        AppointmentRequest other = new AppointmentRequest("b", "p", "g", "병원", "", "", "", "",
                AppointmentStatus.COMPLETED, "m");
        assertTrue(ChatMilestones.finished(other, session, guide()).isEmpty());
        assertTrue(ChatMilestones.finished(request, session, null).isEmpty());
        session.setStatus(SessionStatus.CANCELED);
        assertTrue(ChatMilestones.finished(request, session, guide()).isEmpty());
    }

    @Test public void matchingEvidenceKeepsThePageUntilRemovalOrRedaction() {
        String kind = CompanionSessionArtifactUploadPolicy.PAYMENT_EVIDENCE;
        session.setStepNotes(new SessionStepNotes(Map.of("PAYMENT_EVIDENCE", "검수 메모"), null, "", 0));
        session.applyCompletionState(0, "", "", 0, "", 0,
                List.of(new CompanionSessionArtifact("f", kind, "합성.pdf", "application/pdf", 128, 1)));
        var first = ChatEvidenceContent.from(7, request, session);
        assertFalse(first.toString().contains("검수"));
        session.applyCompletionState(0, "", "", 0, "", 0,
                List.of(new CompanionSessionArtifact("f", kind, "합성.pdf", "application/pdf", 128, 1)));
        assertEquals(first, ChatEvidenceContent.from(7, request, session));
        session.setStepNotes(SessionStepNotes.EMPTY);
        var noText = ChatEvidenceContent.from(7, request, session);
        assertNotEquals(first, noText);
        session.applyCompletionState(0, "", "", 0, "", 0, List.of());
        assertNotEquals(noText, ChatEvidenceContent.from(7, request, session));
    }

    @Test public void authorizationOrMedicationChangesInvalidateThePrescription() {
        session.setRealtimeSessionId("first");
        session.setMedicationNote("새 처방");
        var first = ChatEvidenceContent.from(8, request, session);
        session.setRealtimeSessionId("new");
        var reassigned = ChatEvidenceContent.from(8, request, session);
        assertNotEquals(first, reassigned);
        session.setMedicationNote("");
        assertNotEquals(reassigned, ChatEvidenceContent.from(8, request, session));
    }

    private ChatMilestones timeline(String id, long end, int... groups) {
        List<ChatMilestones.Card> steps = new ArrayList<>();
        for (int group : groups) steps.add(new ChatMilestones.Card(group, "완료", ""));
        return new ChatMilestones(id, "", steps, "", false, end);
    }

    private List<CompanionChatMessageItemModel> messages(long... timestamps) {
        List<CompanionChatMessageItemModel> list = new ArrayList<>();
        for (long time : timestamps) {
            list.add(new CompanionChatMessageItemModel(time, "", "", "", "", false, false, List.of()));
        }
        return list;
    }

    @Test public void newMessageFollowsSeenStepsEvenWhenEarlierMessagesRollOff() {
        var order = new ChatMilestoneOrder();
        assertArrayEquals(new int[]{1}, order.positions(timeline("s", 0, 1), messages(10)));
        assertArrayEquals(new int[]{1, 2}, order.positions(timeline("s", 0, 1, 2), messages(10, 20)));
        assertArrayEquals(new int[]{0, 1}, order.positions(timeline("s", 0, 1, 2), messages(20, 30)));
        assertArrayEquals(new int[]{2}, order.positions(timeline("other", 0, 1), messages(20, 30)));
        order.clear();
        assertArrayEquals(new int[]{0}, order.positions(timeline("other", 0, 1), messages()));
        assertArrayEquals(new int[]{0}, order.positions(timeline("other", 0, 1), messages(40)));
    }

    @Test public void endOfCareBoundsOldStepsWithoutMovingReportAheadOfLaterMessages() {
        assertArrayEquals(new int[]{1, 1, 2}, new ChatMilestoneOrder().positions(
                timeline("s", 12, 1, 9, 10), messages(10, 15)));
    }
}
