package com.example.bodeul.ui.manager;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.ComponentDialog;
import androidx.appcompat.widget.AppCompatButton;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.CompanionSession;
import com.example.bodeul.domain.model.ManagerDashboard;
import com.example.bodeul.util.EnvironmentModeBadgeHelper;
import com.google.android.material.button.MaterialButton;

import java.util.function.Consumer;

/** 접수 단계 전용 위계와 기존 가이드 위계의 전환을 담당한다. */
final class ManagerGuideReceptionBinder {
    private final View receptionContent;
    private final View receptionToolbar;
    private final View defaultToolbar;
    private final LinearLayout scrollContent;
    private final View legacySummary;
    private final View legacyFocus;
    private final View actionsTitle;
    private final View actionsHelper;
    private final View fieldNoteCard;
    private final TextView mode;
    private final TextView subtitle;
    private final TextView receptionToolbarTitle;
    private final TextView patient;
    private final TextView hospital;
    private final TextView lastShare;
    private final ManagerGuideReceptionInputs inputs;
    private final AppCompatButton share;
    private final MaterialButton toggleFieldNote;
    private boolean fieldNoteExpanded;
    private String boundSessionId = "";
    private CompanionSession session;
    private String boundStep = "";
    private String previousUpdate = "";
    private ComponentDialog confirmation;

    ManagerGuideReceptionBinder(View root) {
        receptionContent = root.findViewById(R.id.managerGuideReceptionContent);
        receptionToolbar = root.findViewById(R.id.guideReceptionToolbar);
        defaultToolbar = root.findViewById(R.id.guideDefaultToolbar);
        scrollContent = root.findViewById(R.id.guideScrollContent);
        legacySummary = root.findViewById(R.id.cardGuideLegacySummary);
        legacyFocus = root.findViewById(R.id.cardGuideLegacyFocus);
        actionsTitle = root.findViewById(R.id.textGuideActionsTitle);
        actionsHelper = root.findViewById(R.id.textGuideActionsHelper);
        fieldNoteCard = root.findViewById(R.id.cardGuideNotesActions);
        mode = root.findViewById(R.id.textGuideMode);
        subtitle = root.findViewById(R.id.textGuideSubtitle);
        receptionToolbarTitle = root.findViewById(R.id.textGuideReceptionToolbarTitle);
        patient = root.findViewById(R.id.textGuideReceptionPatient);
        hospital = root.findViewById(R.id.textGuideReceptionHospital);
        lastShare = root.findViewById(R.id.textGuideReceptionLastShare);
        inputs = new ManagerGuideReceptionInputs(root);
        share = root.findViewById(R.id.buttonGuideReceptionShare);
        toggleFieldNote = root.findViewById(R.id.buttonGuideReceptionFieldNote);
        toggleFieldNote.setOnClickListener(view -> {
            fieldNoteExpanded = !fieldNoteExpanded;
            bindFieldNoteToggle();
        });
    }

    void bind(ManagerGuideScreenModel model, ManagerDashboard dashboard, boolean mutationInFlight) {
        boolean receptionStep = "RECEPTION_QUEUE".equals(
                model.getPresentationStepCode());
        receptionContent.setVisibility(receptionStep ? View.VISIBLE : View.GONE);
        receptionToolbar.setVisibility(receptionStep ? View.VISIBLE : View.GONE);
        defaultToolbar.setVisibility(receptionStep ? View.GONE : View.VISIBLE);
        setScrollTopPadding(receptionStep ? 0 : 24);
        if (!receptionStep) {
            if (session != null) {
                setShareEnabled(false);
                inputs.clear();
                session = null;
                boundSessionId = "";
            }
            fieldNoteExpanded = false;
            EnvironmentModeBadgeHelper.bind(mode, model.getModeLabel());
            return;
        }

        session = dashboard == null ? null : dashboard.getSession();
        String sessionId = session == null ? "" : session.getId();
        if (ManagerGuideReceptionDraftPolicy.shouldClear(boundSessionId, sessionId)
                || !TextUtils.equals(boundStep, model.getCurrentStepCode())) {
            dismissConfirmation();
            inputs.clear();
            fieldNoteExpanded = false;
        }
        boundSessionId = sessionId;
        boundStep = model.getCurrentStepCode();

        mode.setVisibility(View.GONE);
        subtitle.setVisibility(View.GONE);
        receptionToolbarTitle.setText(model.getTitle());
        legacySummary.setVisibility(View.GONE);
        legacyFocus.setVisibility(View.GONE);
        actionsTitle.setVisibility(View.GONE);
        actionsHelper.setVisibility(View.GONE);
        bindFieldNoteToggle();

        String patientName = dashboard == null || dashboard.getPatient() == null
                ? "" : dashboard.getPatient().getName();
        if (TextUtils.isEmpty(patientName) && dashboard != null
                && dashboard.getAppointmentRequest() != null) {
            patientName = dashboard.getAppointmentRequest().getPatientName();
        }
        patient.setText(TextUtils.isEmpty(patientName)
                ? R.string.guide_reception_patient_unknown
                : R.string.guide_reception_patient_label);
        if (!TextUtils.isEmpty(patientName)) {
            patient.setText(patient.getContext().getString(
                    R.string.guide_reception_patient_name_format, patientName));
        }

        AppointmentRequest request = dashboard == null ? null : dashboard.getAppointmentRequest();
        String hospitalName = request == null ? "" : request.getHospitalName();
        String departmentName = request == null ? "" : request.getDepartmentName();
        if (TextUtils.isEmpty(hospitalName) && TextUtils.isEmpty(departmentName)) {
            hospital.setText(R.string.guide_reception_hospital_unknown);
        } else if (TextUtils.isEmpty(departmentName)) {
            hospital.setText(hospitalName);
        } else if (TextUtils.isEmpty(hospitalName)) {
            hospital.setText(departmentName);
        } else {
            hospital.setText(hospital.getContext().getString(
                    R.string.guide_reception_hospital_format, hospitalName, departmentName));
        }

        String guardianUpdate = model.getGuardianUpdate();
        if (!TextUtils.equals(previousUpdate, guardianUpdate)) dismissConfirmation();
        previousUpdate = guardianUpdate;
        lastShare.setVisibility(TextUtils.isEmpty(guardianUpdate) ? View.GONE : View.VISIBLE);
        lastShare.setText(TextUtils.isEmpty(guardianUpdate) ? "" : lastShare.getContext().getString(
                R.string.guide_reception_last_share_format, guardianUpdate));
        setShareEnabled(!TextUtils.isEmpty(sessionId) && model.isInputsEnabled() && !mutationInFlight);
    }

    void hideForState() {
        setShareEnabled(false);
        receptionContent.setVisibility(View.GONE);
        receptionToolbar.setVisibility(View.GONE);
        defaultToolbar.setVisibility(View.VISIBLE);
        setScrollTopPadding(24);
    }

    void setShareEnabled(boolean enabled) {
        if (!enabled) dismissConfirmation();
        inputs.setWritable(enabled);
    }

    private void bindFieldNoteToggle() {
        fieldNoteCard.setVisibility(fieldNoteExpanded ? View.VISIBLE : View.GONE);
        toggleFieldNote.setText(fieldNoteExpanded
                ? R.string.guide_reception_field_note_close
                : R.string.guide_reception_field_note_open);
    }

    private void setScrollTopPadding(int topDp) {
        int topPx = Math.round(topDp * scrollContent.getResources().getDisplayMetrics().density);
        scrollContent.setPadding(
                scrollContent.getPaddingLeft(), topPx,
                scrollContent.getPaddingRight(), scrollContent.getPaddingBottom());
    }

    void dismissConfirmation() {
        if (confirmation != null) {
            confirmation.dismiss();
            confirmation = null;
        }
    }

    void confirmShare(Activity owner, Consumer<String> send) {
        if (confirmation != null || session == null || !share.isShown() || !share.isEnabled()) return;
        String message = inputs.message();
        if (message == null) return;
        String sessionId = boundSessionId;
        String managerId = session.getManagerUserId();
        String step = session.getCurrentStepCode();
        String update = session.getGuardianUpdate();
        int order = session.getCurrentStepOrder();
        inputs.finishInput();
        ComponentDialog dialog = new ComponentDialog(owner);
        confirmation = dialog;
        dialog.setContentView(R.layout.dialog_guide_reception_share);
        dialog.setOnDismissListener(unused -> {
            if (confirmation == dialog) confirmation = null;
        });
        dialog.findViewById(R.id.buttonGuideReceptionCancel).setOnClickListener(v -> dialog.dismiss());
        dialog.findViewById(R.id.buttonGuideReceptionConfirm).setOnClickListener(v -> {
            if (confirmation != dialog || !dialog.isShowing()) return;
            dismissConfirmation();
            // 실시간 갱신과 중복 탭 모두 확인창을 열었던 시점의 값으로만 처리한다.
            if (session == null || !share.isShown() || !share.isEnabled()
                    || !TextUtils.equals(sessionId, session.getId())
                    || !TextUtils.equals(managerId, session.getManagerUserId())
                    || !TextUtils.equals(step, session.getCurrentStepCode())
                    || order != session.getCurrentStepOrder()
                    || !TextUtils.equals(update, session.getGuardianUpdate())
                    || !message.equals(inputs.message())) return;
            send.accept(message);
        });
        dialog.show();
        var window = dialog.getWindow();
        if (window != null) {
            float density = owner.getResources().getDisplayMetrics().density;
            int width = Math.min(Math.round(314 * density),
                    owner.getWindow().getDecorView().getWidth() - Math.round(30 * density));
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(width > 0 ? width : ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }
}
