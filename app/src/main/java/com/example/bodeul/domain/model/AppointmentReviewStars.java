package com.example.bodeul.domain.model;

/** 세 항목 모두 선택된 경우만 저장한다. 기존 종합 만족도와 변환하지 않는다. */
public record AppointmentReviewStars(int kindness, int professionalism, int communication) {
    public AppointmentReviewStars {
        if (kindness < 1 || kindness > 5 || professionalism < 1 || professionalism > 5
                || communication < 1 || communication > 5) {
            throw new IllegalArgumentException("별점은 항목마다 1~5점이어야 합니다.");
        }
    }
}
