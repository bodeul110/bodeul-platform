package com.bodeul.core.appointment;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;

record PreviewCareDetails(String sex, int age, int heightCm, int weightKg,
                          List<String> questions, String emergencyPhone) {

    PreviewCareDetails {
        questions = List.copyOf(questions);
    }

    static PreviewCareDetails parse(JsonNode node) {
        JsonNode questions = node.path("questions");
        JsonNode phone = node.path("emergencyPhone");
        JsonNode sex = node.path("sex");
        if (!node.isObject() || node.size() != 6
                || !sex.isTextual() || !Set.of("MALE", "FEMALE").contains(sex.textValue())
                || !phone.isTextual() || !phone.textValue().matches("0[0-9]{8,10}")
                || !questions.isArray() || questions.size() > 4) {
            throw invalid();
        }
        List<String> normalized = new ArrayList<>();
        for (JsonNode item : questions) {
            if (!item.isTextual()) throw invalid();
            String text = item.textValue().strip();
            if (text.isBlank() || text.length() > 100 || text.indexOf('\0') >= 0) throw invalid();
            normalized.add(text);
        }
        return new PreviewCareDetails(sex.textValue(), integer(node.path("age"), 1, 120),
                integer(node.path("heightCm"), 30, 250), integer(node.path("weightKg"), 1, 350),
                normalized, phone.textValue());
    }

    private static int integer(JsonNode value, int min, int max) {
        if (!value.isIntegralNumber() || !value.canConvertToInt()
                || value.intValue() < min || value.intValue() > max) throw invalid();
        return value.intValue();
    }

    private static AppointmentException invalid() {
        return AppointmentException.invalidRequest("신체 정보와 진료 질문, 비상 연락처를 확인해 주세요.");
    }

    @Override
    public String toString() {
        return "PreviewCareDetails[비공개]";
    }
}
