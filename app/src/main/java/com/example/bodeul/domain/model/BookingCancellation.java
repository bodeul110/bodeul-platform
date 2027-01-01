package com.example.bodeul.domain.model;

/** 사용자가 실제로 확인한 예약과 취소 사유를 함께 전달한다. */
public record BookingCancellation(String accountId, String requestId, AppointmentStatus status, long version,
                                  String managerId, String appointmentAt, String payment, long paymentVersion,
                                  String reasonCode, String memo) {
    public static BookingCancellation capture(User user, AppointmentRequest request) {
        if (user == null || user.getRole() != UserRole.PATIENT || user.getId() == null || user.getId().isEmpty()
                || request == null || request.getId() == null || request.getId().isEmpty()
                || (request.getStatus() != AppointmentStatus.REQUESTED && request.getStatus() != AppointmentStatus.MATCHED)) {
            return null;
        }
        return new BookingCancellation(user.getId(), request.getId(), request.getStatus(), request.getServerVersion(),
                request.getManagerUserId(), request.getAppointmentAt(), request.getPaymentStatusCode(), request.getPreviewPaymentVersion(),
                "", "");
    }

    public BookingCancellation withReason(String code, String note) {
        return new BookingCancellation(accountId, requestId, status, version, managerId, appointmentAt,
                payment, paymentVersion, code, note.trim());
    }

    public boolean matchesUser(User user) {
        return user != null && user.getRole() == UserRole.PATIENT && accountId != null && !accountId.isEmpty()
                && accountId.equals(user.getId());
    }

    public boolean matches(User user, AppointmentRequest current) {
        return withReason("", "").equals(capture(user, current));
    }

    @Override public String toString() { return "BookingCancellation[비공개]"; }
}
