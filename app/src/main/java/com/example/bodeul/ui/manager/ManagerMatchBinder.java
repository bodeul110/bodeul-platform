package com.example.bodeul.ui.manager;

import android.content.Context;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.ui.booking.BookingStatusCoordinator;
import com.example.bodeul.ui.common.BookingCareText;
import com.example.bodeul.ui.common.HospitalThumbnail;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.ManagerMatchOffer;

final class ManagerMatchBinder {
    private ManagerMatchBinder() {}

    static void hospital(View root, ManagerMatchOffer offer) {
        Context context = root.getContext();
        ((TextView) root.findViewById(R.id.textMatchHospital)).setText(offer.getHospital());
        ((TextView) root.findViewById(R.id.textMatchTime)).setText(date(context, offer.getMeetingAt()));
        HospitalThumbnail.bind(root.findViewById(R.id.imageMatchHospital), offer.getHospital());
        TextView tag = root.findViewById(R.id.textMatchHospitalTag);
        if (tag != null) {
            boolean scheduled = !offer.getHospitalAt().isEmpty();
            tag.setVisibility(scheduled ? View.VISIBLE : View.GONE);
            if (scheduled) tag.setText(context.getString(R.string.match_tag_hospital,
                    ManagerMatchSchedule.display(offer.getHospitalAt(), "HH:mm")));
        }
    }

    static void detail(View root, ManagerMatchOffer offer, @Nullable AppointmentRequest confirmed) {
        hospital(root, offer);
        LinearLayout patient = root.findViewById(R.id.layoutMatchPatient);
        patient.removeAllViews();
        if (confirmed == null) {
            note(patient, R.string.match_privacy);
        } else {
            patientRows(patient, confirmed);
        }
        meeting(root, offer, confirmed, false);
        root.findViewById(R.id.buttonMatchNotes).setVisibility(confirmed == null ? View.GONE : View.VISIBLE);
        TextView button = root.findViewById(R.id.buttonMatchSubmit);
        button.setEnabled(true);
        button.setText(confirmed == null ? R.string.match_submit : R.string.match_history);
    }

    static void patientRows(LinearLayout patient, AppointmentRequest confirmed) {
        row(patient, R.string.match_patient_name, confirmed.getPatientName(), false);
        var care = BuildConfig.CARE_DETAILS_PREVIEW ? confirmed.getCareDetails() : null;
        if (care != null && care.valid()) {
            row(patient, R.string.final_booking_status_sex_age,
                    BookingStatusCoordinator.sexAge(patient.getContext(), care), false);
            row(patient, R.string.final_booking_status_height_weight,
                    BookingStatusCoordinator.heightWeight(patient.getContext(), care), false);
        }
        row(patient, R.string.match_phone, confirmed.getPatientPhone(), false);
        row(patient, R.string.match_notice, confirmed.getSpecialNotes(), false);
    }

    static void meeting(View root, ManagerMatchOffer offer, @Nullable AppointmentRequest confirmed, boolean shortForm) {
        if (confirmed != null) {
            assignedMeeting(root, confirmed, shortForm);
            return;
        }
        bindMeeting(root, offer.getHospitalAt(), offer.getMeetingAt(), null, shortForm);
    }

    static void assignedMeeting(View root, AppointmentRequest request, boolean shortForm) {
        bindMeeting(root, request.getHospitalAppointmentAt(), request.getAppointmentAt(), request, shortForm);
    }

    private static void bindMeeting(View root, String visit, String meeting,
            @Nullable AppointmentRequest confirmed, boolean shortForm) {
        Context context = root.getContext();
        LinearLayout card = root.findViewById(R.id.layoutMatchMeeting);
        card.removeAllViews();
        String restricted = context.getString(R.string.match_restricted);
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
        var care = BuildConfig.CARE_DETAILS_PREVIEW ? confirmed.getCareDetails() : null;
        if (care != null) {
            View card = addInfo(parent, R.layout.item_match_note, R.string.instructions_questions, "");
            TextView questions = card.findViewById(R.id.textMatchValue);
            questions.setText(BookingCareText.questions(questions, care));
        }
        addInfo(parent, R.layout.item_match_note, R.string.match_notice, confirmed.getSpecialNotes());
        if (care != null) {
            addInfo(parent, R.layout.item_match_note, R.string.instructions_emergency,
                    BookingCareText.emergencyPhone(care));
        }
    }

    static void note(LinearLayout card, int message) {
        TextView text = new TextView(card.getContext(), null, 0, R.style.MatchText);
        text.setText(message);
        card.addView(text);
    }

    static void stackIfCompact(LinearLayout group) {
        android.content.res.Configuration config = group.getResources().getConfiguration();
        if (config.fontScale <= 1.15f && config.screenWidthDp >= 350) return;
        group.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < group.getChildCount(); i++) {
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) group.getChildAt(i).getLayoutParams();
            if (params.weight > 0) params.width = LinearLayout.LayoutParams.MATCH_PARENT;
            params.weight = 0;
            params.setMarginEnd(0);
        }
    }

    static View row(LinearLayout card, int key, String value, boolean shorten) {
        View row = addInfo(card, R.layout.item_match_info, key, value);
        stackIfCompact((LinearLayout) row);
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

    static String date(Context context, String value) {
        return ManagerMatchSchedule.display(value, context.getString(R.string.match_time_format));
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
