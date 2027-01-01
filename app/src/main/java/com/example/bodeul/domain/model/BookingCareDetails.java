package com.example.bodeul.domain.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 검수용 예약 한 건에만 연결한다. 계정 프로필이나 일반 특이사항에 복사하지 않는다. */
public record BookingCareDetails(String sex, int age, int heightCm, int weightKg,
                                 List<String> questions, String emergencyPhone) {
    public static final int MAX_QUESTIONS = 4;
    public static final int MAX_QUESTION_LENGTH = 100;

    public BookingCareDetails {
        List<String> entries = new ArrayList<>();
        for (String question : questions) {
            entries.add(question == null ? "" : question.trim());
        }
        questions = Collections.unmodifiableList(entries);
    }

    public boolean valid() {
        if (!("MALE".equals(sex) || "FEMALE".equals(sex))
                || age < 1 || age > 120 || heightCm < 30 || heightCm > 250 || weightKg < 1 || weightKg > 350
                || emergencyPhone == null || !emergencyPhone.matches("0[0-9]{8,10}")
                || questions.size() > MAX_QUESTIONS) return false;
        for (String question : questions) {
            if (question.isEmpty() || question.length() > MAX_QUESTION_LENGTH || question.indexOf(0) >= 0) return false;
        }
        return true;
    }

    public BookingCareDetails withInstructions(List<String> editedQuestions, String phone) {
        return new BookingCareDetails(sex, age, heightCm, weightKg, editedQuestions, phone);
    }

    @Override public String toString() {
        return "BookingCareDetails[비공개]";
    }
}
