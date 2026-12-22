package com.example.bodeul.domain.model;

/** 사용자가 실제로 확인한 예약을 고정한다. 취소 사유와 메모는 저장소 계약에 넣지 않는다. */
public record BookingCancellation(String accountId, String requestId, AppointmentStatus status, long version,
                                  String managerId, String appointmentAt, String payment, long paymentVersion) {
    public static BookingCancellation capture(User user, AppointmentRequest request) {
        if (user == null || user.getRole() != UserRole.PATIENT || user.getId() == null || user.getId().isEmpty()
                || request == null || request.getId() == null || request.getId().isEmpty()
                || (request.getStatus() != AppointmentStatus.REQUESTED && request.getStatus() != AppointmentStatus.MATCHED)) {
            return null;
        }
        return new BookingCancellation(user.getId(), request.getId(), request.getStatus(), request.getServerVersion(),
                request.getManagerUserId(), request.getAppointmentAt(), request.getPaymentStatusCode(), request.getPreviewPaymentVersion());
    }

    public boolean matchesUser(User user) {
        return user != null && user.getRole() == UserRole.PATIENT && accountId != null && !accountId.isEmpty()
                && accountId.equals(user.getId());
    }

    public boolean matches(User user, AppointmentRequest current) {
        return equals(capture(user, current));
    }
}
