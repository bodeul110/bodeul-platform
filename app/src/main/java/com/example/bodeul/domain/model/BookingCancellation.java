package com.example.bodeul.domain.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Locale;

/** 사용자가 실제로 확인한 예약과 취소 사유를 함께 전달한다. */
public record BookingCancellation(String accountId, String requestId, AppointmentStatus status, long version,
                                  String managerId, String appointmentAt, String payment, long paymentVersion,
                                  String reasonCode, String memo) {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter MEETING = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT);

    public static boolean available(UserRole role, AppointmentRequest request) {
        return role == UserRole.PATIENT && request != null
                && withinWindow(request.getStatus(), request.getAppointmentAt(), LocalDate.now(SEOUL));
    }

    // 매칭 후에는 48시간이 아니라 서울의 만남일 이틀 전 0시부터 취소할 수 없다.
    static boolean withinWindow(AppointmentStatus status, String time, LocalDate today) {
        if (status == AppointmentStatus.REQUESTED) return true;
        if (status != AppointmentStatus.MATCHED || time == null) return false;
        try {
            return LocalDateTime.parse(time.trim(), MEETING).toLocalDate().isAfter(today.plusDays(2));
        } catch (DateTimeParseException invalid) {
            return false;
        }
    }

    public static BookingCancellation capture(User user, AppointmentRequest request) {
        if (user == null || user.getRole() != UserRole.PATIENT || user.getId() == null || user.getId().isEmpty()
                || request == null || request.getId() == null || request.getId().isEmpty()
                || !available(user.getRole(), request)) {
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
                && accountId.equals(user.getId()) && withinWindow(status, appointmentAt, LocalDate.now(SEOUL));
    }

    public boolean matches(User user, AppointmentRequest current) {
        return withReason("", "").equals(capture(user, current));
    }

    @Override public String toString() { return "BookingCancellation[비공개]"; }
}
