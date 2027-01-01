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

    public boolean isSimulatedPaid() {
        return this == PREVIEW_CARD_SIMULATED || this == PREVIEW_DEPOSIT_SIMULATED;
    }

    // 예약 반납은 재매칭 대기 상태다. 취소 확정된 유상 모의 건만 전액을 한 번 반영한다.
    public int simulatedRefund(boolean canceled, int amount) {
        return canceled && isSimulatedPaid() && amount > 0 ? amount : 0;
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
