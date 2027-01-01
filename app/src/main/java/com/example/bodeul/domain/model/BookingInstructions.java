package com.example.bodeul.domain.model;

/** 한 예약의 화면에 표시한 버전과 전달사항만 함께 보낸다. */
public record BookingInstructions(long version, String condition, String medication, String notes,
                                  BookingCareDetails careDetails) {
    public static final int MAX_LENGTH = 2_000;

    public BookingInstructions(long version, String condition, String medication, String notes) {
        this(version, condition, medication, notes, null);
    }

    public BookingInstructions {
        condition = clean(condition);
        medication = clean(medication);
        notes = clean(notes);
    }

    public static BookingInstructions from(AppointmentRequest request) {
        return new BookingInstructions(request.getServerVersion(), request.getPatientConditionSummary(),
                request.getMedicationSummary(), request.getSpecialNotes(), request.getCareDetails());
    }

    public boolean valid() {
        return version >= 0 && !condition.isEmpty() && condition.length() <= MAX_LENGTH
                && medication.length() <= MAX_LENGTH && notes.length() <= MAX_LENGTH
                && (careDetails == null || careDetails.valid());
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    @Override public String toString() {
        return "BookingInstructions[version=" + version + "]";
    }
}
