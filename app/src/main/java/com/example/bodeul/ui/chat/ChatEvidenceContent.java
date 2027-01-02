package com.example.bodeul.ui.chat;

import com.example.bodeul.data.CompanionSessionArtifactUploadPolicy;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.CompanionSession;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 재인가된 항목이 같으면 증빙을 다시 받지 않고 사용자가 펼친 PDF 페이지를 유지한다. */
record ChatEvidenceContent(String session, List<Part> files, List<String> visibleText, long receivedAt) {
    private record Part(String id, String type, long bytes, long created) {
        @Override public String toString() { return "Part[비공개]"; }
    }

    static ChatEvidenceContent from(int group, AppointmentRequest request, CompanionSession session) {
        if (group != 7 && group != 8) throw new IllegalArgumentException();
        String kind = group == 7 ? CompanionSessionArtifactUploadPolicy.PAYMENT_EVIDENCE
                : CompanionSessionArtifactUploadPolicy.PRESCRIPTION_IMAGE;
        List<Part> files = new ArrayList<>();
        for (var item : session.getArtifacts(kind)) {
            files.add(new Part(item.getId(), item.getContentType(), item.getSizeBytes(), item.getCreatedAtMillis()));
        }
        var notes = session.getStepNotes();
        if (group == 7) {
            return new ChatEvidenceContent(session.getRealtimeSessionId(), files,
                    Arrays.asList(notes.get("PAYMENT_EVIDENCE"), notes.get("LEGACY_CORE_PAYMENT")), 0);
        }
        return new ChatEvidenceContent(session.getRealtimeSessionId(), files,
                Arrays.asList(request.getMedicationSummary(), session.getMedicationNote(),
                        notes.get("PHARMACY_ROUTE"), session.getPharmacySummary()), notes.getReceivedAtMillis());
    }

    @Override public String toString() { return "ChatEvidenceContent[비공개]"; }
}
