package com.example.bodeul.ui.manager;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.ui.booking.BookingAppointmentDateTime;
import com.example.bodeul.ui.booking.RecordedPlaceMap;
import com.example.bodeul.ui.common.DetailViews;
import com.example.bodeul.ui.common.HospitalThumbnail;

import java.util.regex.Pattern;

/** 채팅에서 이미 끝난 단계를 열 때 사용한다. 값이 없는 항목을 예시로 채우지 않는다. */
final class StepRecordCards {
    private static final Pattern WAIT = Pattern.compile("^접수 대기 정보 · 대기번호 (.{1,64}) · 예상 대기 ([1-9][0-9]{0,2})분$");
    private final LinearLayout body;
    private final Context context;

    StepRecordCards(LinearLayout body) {
        this.body = body;
        context = body.getContext();
    }

    private int dp(int value) { return DetailViews.dp(context, value); }

    private TextView text(LinearLayout parent, CharSequence value, int style) {
        TextView view = DetailViews.text(parent, value, style);
        view.setSaveEnabled(false);
        return view;
    }

    private LinearLayout card(boolean outlined) {
        LinearLayout box = DetailViews.column(body, false);
        box.setBackgroundResource(outlined ? R.drawable.bg_final_guide_outline : R.drawable.bg_final_guide_measurement);
        box.setPadding(dp(15), dp(18), dp(15), dp(18));
        box.setElevation(dp(2));
        DetailViews.space(body, 20);
        return box;
    }

    private void subtitle(CharSequence value) {
        if (value == null || value.length() == 0) return;
        TextView label = text(body, value, R.style.FinalGuideHelper);
        label.setGravity(Gravity.CENTER);
        DetailViews.muted(label);
        DetailViews.space(body, 24);
    }

    void patient(AppointmentRequest request) {
        String name = request.getPatientName();
        if (name == null || name.trim().isEmpty()) return;
        LinearLayout box = card(true);
        text(box, context.getString(R.string.guide_reception_patient_name_format, name), R.style.FinalGuideSection);
        var details = request.getCareDetails();
        if (details != null && details.valid()) {
            String sex = context.getString("FEMALE".equals(details.sex()) ? R.string.booking_care_female : R.string.booking_care_male);
            DetailViews.space(box, 5);
            DetailViews.muted(text(box, context.getString(R.string.record_demographics, sex, details.age(),
                    details.heightCm(), details.weightKg()), R.style.FinalProfileBody));
        }
    }

    void meeting(AppointmentRequest request, boolean returning) {
        String time = BookingAppointmentDateTime.display(request.getAppointmentAt(), "MM.dd(E) a hh:mm");
        if (!returning && !time.isEmpty()) subtitle(context.getString(R.string.record_meeting_time, time));
        patient(request);
        String label = request.getMeetingPlace();
        if (label == null || label.trim().isEmpty()) return;
        RecordedPlaceMap.add(body, request, false);
        TextView title = text(body, context.getText(returning ? R.string.record_return_place : R.string.record_meeting_place),
                R.style.FinalSettingsLabel);
        title.setBackgroundResource(R.drawable.bg_record_location_title);
        title.setTextColor(ContextCompat.getColor(context, R.color.final_surface));
        title.setGravity(Gravity.CENTER);
        title.setMinimumHeight(dp(38));
        title.setPadding(dp(12), dp(8), dp(12), dp(8));
        TextView address = text(body, label, R.style.FinalSettingsValue);
        address.setPadding(dp(15), dp(14), dp(15), dp(14));
        DetailViews.space(body, 16);
    }

    void hospital(AppointmentRequest request) {
        String name = request.getHospitalName();
        if (name == null || name.trim().isEmpty()) return;
        LinearLayout row = card(true);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        ImageView image = new ImageView(context);
        image.setBackgroundResource(R.drawable.bg_final_guide_input);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        HospitalThumbnail.bind(image, name);
        row.addView(image, dp(60), dp(60));
        String department = request.getDepartmentName();
        TextView destination = text(row, department == null || department.trim().isEmpty() ? name :
                context.getString(R.string.record_summary_destination, name, department), R.style.FinalGuideLabel);
        destination.setPaddingRelative(dp(14), 0, 0, 0);
        RecordedPlaceMap.add(body, request, true);
    }

    boolean reception(String note) {
        var match = WAIT.matcher(note);
        if (!match.matches()) return false;
        subtitle(context.getText(R.string.record_review));
        pair(body, R.string.guide_reception_queue_label, match.group(1),
                R.string.guide_reception_wait_label, context.getString(R.string.record_wait_minutes, match.group(2)));
        return true;
    }

    boolean vitals(String note) {
        var draft = ManagerGuideVitalsDraft.parse(note);
        if (!draft.structured || (draft.systolic.isEmpty() && draft.diastolic.isEmpty()
                && draft.heartRate.isEmpty() && draft.weight.isEmpty())) return false;
        subtitle(context.getText(R.string.record_vitals_intro));
        if (!draft.systolic.isEmpty() || !draft.diastolic.isEmpty()) {
            LinearLayout box = card(false);
            text(box, context.getText(R.string.guide_vitals_blood_pressure), R.style.FinalGuideSection);
            DetailViews.muted(text(box, context.getText(R.string.record_pressure_unit), R.style.FinalProfileBody));
            DetailViews.space(box, 14);
            pair(box, R.string.guide_vitals_systolic, draft.systolic, R.string.guide_vitals_diastolic, draft.diastolic);
        }
        if (!draft.heartRate.isEmpty()) value(card(false), R.string.guide_vitals_heart_rate,
                context.getString(R.string.step_records_pulse, draft.heartRate));
        if (!draft.weight.isEmpty()) value(card(false), R.string.guide_vitals_weight,
                context.getString(R.string.step_records_weight, draft.weight));
        return true;
    }

    private void pair(LinearLayout host, int left, String first, int right, String second) {
        LinearLayout row = DetailViews.column(host, false);
        boolean stack = needsStackedValues();
        if (!stack) row.setOrientation(LinearLayout.HORIZONTAL);
        if (!first.isEmpty()) value(row, left, first);
        if (!first.isEmpty() && !second.isEmpty()) row.addView(new View(context), dp(10), dp(10));
        if (!second.isEmpty()) value(row, right, second);
    }

    private boolean needsStackedValues() {
        return context.getResources().getConfiguration().fontScale > 1.25f
                || context.getResources().getConfiguration().screenWidthDp < 340;
    }

    private void value(LinearLayout parent, int title, String data) {
        LinearLayout cell = DetailViews.column(parent, false);
        if (parent.getOrientation() == LinearLayout.HORIZONTAL)
            cell.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        cell.setBackgroundResource(R.drawable.bg_final_guide_input);
        cell.setPadding(dp(12), dp(15), dp(12), dp(15));
        DetailViews.muted(text(cell, context.getText(title), R.style.FinalProfileBody));
        DetailViews.space(cell, 10);
        text(cell, data, R.style.FinalGuideSection).setTextSize(19);
    }
}
