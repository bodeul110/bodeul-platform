package com.bodeul.core.session;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.bodeul.core.session.CompanionSessionRepository.SessionRecord;

/** 단계 입력은 동행 버전과 함께 저장한다. 작성 중인 기록과 진료 보조 원문은 매니저만 본다. */
public record SessionStepNotes(Map<String, String> values, Long hospitalMinutes, String finalCondition, String receivedAt) {
    static final SessionStepNotes EMPTY = new SessionStepNotes(Map.of(), null, "", "");
    private static final Set<String> EDITABLE = Set.of("RECEPTION_QUEUE", "LEGACY_CORE_RECEPTION",
            "VITALS_CHECK", "CONSULTATION_SUPPORT", "CONSULTATION_SUMMARY", "PAYMENT_EVIDENCE",
            "LEGACY_CORE_CONSULTATION", "LEGACY_CORE_PAYMENT", "PHARMACY_ROUTE");

    public record Edit(String stepCode, String text) {
        @Override public String toString() { return "Edit[기록 비공개]"; }

        Edit checked(String currentStep) {
            if (stepCode == null || !EDITABLE.contains(stepCode) || !stepCode.equals(currentStep)
                    || text == null || text.length() > 2000 || text.indexOf('\0') >= 0) {
                throw CompanionSessionException.invalidRequest("현재 단계와 기록 내용을 확인해 주세요.");
            }
            return new Edit(stepCode, text.trim());
        }
    }

    record Row(UUID sessionId, String code, String body, Instant completedAt, String condition) {
        @Override public String toString() { return "Row[기록 비공개]"; }
    }

    @Override public String toString() { return "SessionStepNotes[기록 비공개]"; }

    static SessionStepNotes visibleTo(SessionRecord session, List<Row> rows, boolean activeManager,
                                      boolean health, boolean attachments, boolean chat) {
        if (rows.isEmpty()) return EMPTY;
        Map<String, String> notes = new LinkedHashMap<>();
        Instant arrived = null;
        Instant left = null;
        String condition = "";
        String receivedAt = "";
        for (Row row : rows) {
            if (health && row.condition() != null) condition = row.condition();
            if (row.code() == null) continue;
            if (health && "HOSPITAL_ROUTE".equals(row.code())) arrived = row.completedAt();
            if (health && "PAYMENT_EVIDENCE".equals(row.code())) left = row.completedAt();
            if (health && session.pharmacyCompleted() && "PHARMACY_ROUTE".equals(row.code())
                    && row.completedAt() != null) receivedAt = row.completedAt().toString();
            if (row.body() == null || row.body().isBlank()) continue;
            boolean shared = switch (row.code()) {
                case "VITALS_CHECK", "CONSULTATION_SUMMARY", "PHARMACY_ROUTE" -> health;
                case "PAYMENT_EVIDENCE", "LEGACY_CORE_PAYMENT" -> attachments;
                case "RECEPTION_QUEUE", "LEGACY_CORE_RECEPTION" -> chat;
                default -> false;
            };
            if (activeManager || (shared && completed(session, row.code()))) {
                notes.put(row.code(), row.body());
            }
        }
        Long minutes = arrived == null || left == null || left.isBefore(arrived)
                ? null : Duration.between(arrived, left).toMinutes();
        return new SessionStepNotes(Map.copyOf(notes), minutes, condition, receivedAt);
    }

    private static boolean completed(SessionRecord session, String code) {
        return session.guideSnapshot() != null && session.guideSnapshot().steps().stream()
                .anyMatch(step -> code.equals(step.code()) && step.order() < session.currentStepOrder());
    }
}
