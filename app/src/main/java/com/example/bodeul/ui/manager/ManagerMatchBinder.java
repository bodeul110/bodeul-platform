package com.example.bodeul.ui.manager;

import android.content.Context;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.ManagerMatchOffer;

final class ManagerMatchBinder {
    private ManagerMatchBinder() {}

    static void hospital(View root, ManagerMatchOffer offer) {
        Context context = root.getContext();
        ((TextView) root.findViewById(R.id.textMatchHospital)).setText(offer.getHospital());
        ((TextView) root.findViewById(R.id.textMatchTime)).setText(date(context, offer.getMeetingAt()));
        bindThumbnail(root.findViewById(R.id.imageMatchHospital), offer.getHospital());
        TextView tag = root.findViewById(R.id.textMatchHospitalTag);
        if (tag != null) {
            boolean scheduled = !offer.getHospitalAt().isEmpty();
            tag.setVisibility(scheduled ? View.VISIBLE : View.GONE);
            if (scheduled) tag.setText(context.getString(R.string.match_tag_hospital,
                    ManagerMatchSchedule.display(offer.getHospitalAt(), "HH:mm")));
        }
    }

    static void bindThumbnail(ImageView image, String hospital) {
        image.setClipToOutline(true);
        // 원본 사진의 병원과 일치하지 않으면 다른 병원의 외관 대신 공통 병원 표식을 표시한다.
        int thumbnail = thumbnail(hospital == null ? "" : hospital);
        image.setScaleType(thumbnail == R.drawable.ic_map_marker_hospital
                ? ImageView.ScaleType.CENTER_INSIDE : ImageView.ScaleType.CENTER_CROP);
        image.setImageResource(thumbnail);
    }

    static int thumbnail(String hospital) {
        return switch (hospital.replace(" ", "")) {
            case "서울대학교병원" -> R.drawable.bodeul_final_history_hospital;
            case "고려대학교안암병원" -> R.drawable.bodeul_final_match_anam;
            case "강북성심병원" -> R.drawable.bodeul_final_match_gangbuk;
            case "성바오로병원" -> R.drawable.bodeul_final_match_paul;
            case "가천대학교병원" -> R.drawable.bodeul_final_match_gachon;
            default -> R.drawable.ic_map_marker_hospital;
        };
    }

    static void detail(View root, ManagerMatchOffer offer, @Nullable AppointmentRequest confirmed) {
        hospital(root, offer);
        LinearLayout patient = root.findViewById(R.id.layoutMatchPatient);
        patient.removeAllViews();
        if (confirmed == null) {
            note(patient, R.string.match_privacy);
        } else {
            row(patient, R.string.match_patient_name, confirmed.getPatientName(), false);
            row(patient, R.string.match_phone, confirmed.getPatientPhone(), false);
            row(patient, R.string.match_notice, confirmed.getSpecialNotes(), false);
        }
        meeting(root, offer, confirmed, false);
        root.findViewById(R.id.buttonMatchNotes).setVisibility(confirmed == null ? View.GONE : View.VISIBLE);
        TextView button = root.findViewById(R.id.buttonMatchSubmit);
        button.setEnabled(true);
        button.setText(confirmed == null ? R.string.match_submit : R.string.match_history);
    }

    static void meeting(View root, ManagerMatchOffer offer, @Nullable AppointmentRequest confirmed, boolean shortForm) {
        Context context = root.getContext();
        LinearLayout card = root.findViewById(R.id.layoutMatchMeeting);
        card.removeAllViews();
        String restricted = context.getString(R.string.match_restricted);
        String visit = confirmed == null ? offer.getHospitalAt() : confirmed.getHospitalAppointmentAt();
        String meeting = confirmed == null ? offer.getMeetingAt() : confirmed.getAppointmentAt();
        if (shortForm && confirmed == null) {
            if (!TextUtils.isEmpty(visit)) row(card, R.string.match_visit_at, date(context, visit), false);
        } else {
            View department = row(card, R.string.match_department,
                    confirmed == null ? restricted : confirmed.getDepartmentName(), false);
            if (!TextUtils.isEmpty(visit)) {
                TextView extra = department.findViewById(R.id.textMatchVisit);
                extra.setVisibility(View.VISIBLE);
                extra.setText(context.getString(R.string.match_hospital_time, date(context, visit)));
            }
        }
        row(card, R.string.match_meeting_at, context.getString(R.string.match_meeting_time, date(context, meeting)), false);
        if (confirmed != null || !shortForm) {
            row(card, R.string.match_meeting_place, confirmed == null ? restricted : confirmed.getMeetingPlace(), false);
        }
        if (confirmed != null) row(card, R.string.match_notice, confirmed.getSpecialNotes(), shortForm);
    }

    static void notes(LinearLayout parent, AppointmentRequest confirmed) {
        String condition = safe(confirmed.getPatientConditionSummary());
        String medicine = safe(confirmed.getMedicationSummary());
        String combined = condition + (condition.isEmpty() || medicine.isEmpty() ? "" : "\n") + medicine;
        addInfo(parent, R.layout.item_match_note, R.string.match_medical, combined);
        addInfo(parent, R.layout.item_match_note, R.string.match_notice, confirmed.getSpecialNotes());
    }

    static void note(LinearLayout card, int message) {
        TextView text = new TextView(card.getContext(), null, 0, R.style.MatchText);
        text.setText(message);
        card.addView(text);
    }

    private static View row(LinearLayout card, int key, String value, boolean shorten) {
        View row = addInfo(card, R.layout.item_match_info, key, value);
        if (shorten) {
            TextView data = row.findViewById(R.id.textMatchValue);
            data.setMaxLines(2);
            data.setEllipsize(TextUtils.TruncateAt.END);
        }
        return row;
    }

    private static View addInfo(LinearLayout card, int layout, int key, String value) {
        View row = LayoutInflater.from(card.getContext()).inflate(layout, card, false);
        ((TextView) row.findViewById(R.id.textMatchKey)).setText(key);
        TextView data = row.findViewById(R.id.textMatchValue);
        if (safe(value).isEmpty()) data.setText(R.string.match_not_given);
        else data.setText(value);
        card.addView(row);
        return row;
    }

    private static String date(Context context, String value) {
        return ManagerMatchSchedule.display(value, context.getString(R.string.match_time_format));
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
