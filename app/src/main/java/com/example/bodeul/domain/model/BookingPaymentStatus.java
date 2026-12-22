package com.example.bodeul.domain.model;

/**
 * 예약 요청에 남기는 결제 진행 상태를 표현한다.
 */
public enum BookingPaymentStatus {
    PENDING,
    AWAITING_DEPOSIT,
    DEPOSIT_CONFIRMED,
    REVIEW_REQUIRED,
    REFUND_REQUESTED,
    REFUNDED,
    CANCELED,
    AUTHORIZED,
    DEFERRED,
    PREVIEW_MATCHING,
    PREVIEW_DEPOSIT_DUE,
    PREVIEW_CARD_SIMULATED,
    PREVIEW_DEPOSIT_SIMULATED,
    PREVIEW_EXPIRED,
    UNKNOWN;

    public boolean isPreview() {
        return name().startsWith("PREVIEW_");
    }

    public static BookingPaymentStatus fromValue(String rawValue) {
        if (rawValue == null || rawValue.trim().isEmpty()) {
            return UNKNOWN;
        }
        try {
            return BookingPaymentStatus.valueOf(rawValue.trim());
        } catch (IllegalArgumentException exception) {
            return UNKNOWN;
        }
    }
}
