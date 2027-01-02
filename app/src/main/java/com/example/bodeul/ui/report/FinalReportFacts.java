package com.example.bodeul.ui.report;

import android.content.Context;
import com.example.bodeul.R;
import com.example.bodeul.data.map.KakaoPlaceCoordinate;
import com.example.bodeul.domain.model.BookingCareDetails;
import com.example.bodeul.domain.model.SessionStepNotes;
import com.example.bodeul.ui.common.SessionRecordText;
import java.util.List;

/** 실제 측정·수령·최종 확인 기록만 표시하며 예약 때의 상태를 종료 상태로 추정하지 않는다. */
record FinalReportFacts(String duration, String condition, String measurements, String received) {
    static final FinalReportFacts EMPTY = new FinalReportFacts("", "", "", "");

    static FinalReportFacts from(Context context, SessionStepNotes notes) {
        Long minutes = notes.getHospitalMinutes();
        String time = "";
        if (minutes != null) {
            if (minutes == 0) time = context.getString(R.string.final_report_duration_short);
            else if (minutes < 60) time = context.getString(R.string.final_report_duration_minutes, minutes);
            else if (minutes % 60 == 0) time = context.getString(R.string.final_report_duration_hours, minutes / 60);
            else time = context.getString(R.string.final_report_duration_both, minutes / 60, minutes % 60);
        }
        return new FinalReportFacts(time, SessionRecordText.condition(context, notes.getFinalCondition()),
                notes.get("VITALS_CHECK"), notes.getReceivedAtMillis() == 0 ? ""
                : context.getString(R.string.final_report_insight_received,
                        SessionRecordText.receivedTime(notes.getReceivedAtMillis())));
    }

    static String patient(Context context, String name, BookingCareDetails care) {
        if (care == null || !care.valid() || name == null || name.trim().isEmpty()) return name;
        String sex = context.getString("FEMALE".equals(care.sex()) ? R.string.booking_care_female : R.string.booking_care_male);
        return context.getString(R.string.final_report_patient_age, name, sex, care.age());
    }

    static String verifiedAddress(String hospital, double lat, double lon, List<KakaoPlaceCoordinate> results) {
        if (hospital == null || hospital.trim().isEmpty() || results == null
                || !(lat >= 33 && lat <= 39 && lon >= 124 && lon <= 132)) return "";
        String address = "";
        for (var place : results) {
            if (place == null || place.getName() == null || place.getAddress().isEmpty()
                    || !hospital.replace(" ", "").equals(place.getName().replace(" ", ""))
                    || !(Math.abs(place.getLatitude() - lat) < 0.0003)
                    || !(Math.abs(place.getLongitude() - lon) < 0.0003)) continue;
            if (!address.isEmpty() && !address.equals(place.getAddress())) return "";
            address = place.getAddress();
        }
        return address;
    }

    @Override public String toString() { return "FinalReportFacts[비공개]"; }
}
