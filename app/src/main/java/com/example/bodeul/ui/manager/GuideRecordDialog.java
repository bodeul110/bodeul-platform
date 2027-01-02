package com.example.bodeul.ui.manager;

import android.app.Dialog;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.lifecycle.ViewTreeLifecycleOwner;

import com.example.bodeul.R;
import com.example.bodeul.ui.common.SessionRecordText;
import com.example.bodeul.data.CompanionSessionArtifactUploadPolicy;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.CompanionSession;
import com.example.bodeul.domain.model.SessionStepNotes;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.common.DetailViews;

/** 같은 동행 목록에서 완료한 단계를 다시 열어도 저장·진행 버튼은 생성하지 않는다. */
public final class GuideRecordDialog {
    private enum Mode { CLIENT, MANAGER, FILES_ONLY }
    private final Context context;
    private final LinearLayout body;
    private final CompanionSession session;
    private final SessionStepNotes notes;

    private GuideRecordDialog(LinearLayout body, CompanionSession session) {
        this.body = body;
        this.context = body.getContext();
        this.session = session;
        notes = session.getStepNotes();
    }

    public static void show(View source, int group, AppointmentRequest request,
                            CompanionSession session, String fallback) {
        if (group < 1 || group > 9) return;
        open(source, group, request, session, fallback, Mode.CLIENT);
    }

    static void showManagerRecord(View source, int group, AppointmentRequest request,
                                  CompanionSession session, String fallback) {
        open(source, group, request, session, fallback, Mode.MANAGER);
    }

    static void bindFileLink(TextView link, int group, AppointmentRequest request, CompanionSession session) {
        String kind = group == 7 ? CompanionSessionArtifactUploadPolicy.PAYMENT_EVIDENCE
                : CompanionSessionArtifactUploadPolicy.PRESCRIPTION_IMAGE;
        boolean available = request != null && session != null && !session.getArtifacts(kind).isEmpty()
                && !android.text.TextUtils.isEmpty(session.getRealtimeSessionId()) && session.getAppointmentRequestId() != null
                && session.getAppointmentRequestId().equals(request.getId());
        link.setOnClickListener(available ? v -> open(v, group, request, session, "", Mode.FILES_ONLY) : null);
        link.setClickable(available);
        link.setFocusable(available);
        link.setMinHeight(available ? Math.round(48 * link.getResources().getDisplayMetrics().density) : 0);
        if (available) {
            link.append("  ·  ");
            android.text.SpannableString action = new android.text.SpannableString(
                    link.getContext().getText(R.string.step_records_view_file));
            action.setSpan(new android.text.style.UnderlineSpan(), 0, action.length(), 0);
            link.append(action);
        }
    }

    private static void open(View source, int group, AppointmentRequest request,
                             CompanionSession session, String fallback, Mode mode) {
        boolean filesOnly = mode == Mode.FILES_ONLY;
        var owner = ViewTreeLifecycleOwner.get(source);
        if (owner == null || !owner.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)
                || session == null || request == null || request.getId() == null
                || !request.getId().equals(session.getAppointmentRequestId())) return;
        Dialog dialog = new Dialog(source.getContext(), R.style.Theme_Bodeul_SurfaceWindow);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.setContentView(R.layout.dialog_step_records);
        dialog.findViewById(R.id.stepRecordBack).setOnClickListener(v -> dialog.dismiss());
        TextView title = dialog.findViewById(R.id.stepRecordTitle);
        int fileTitle = group == 7 ? R.string.step_records_payment : R.string.step_records_prescription;
        title.setText(filesOnly ? fileTitle : GuideDisplayGroups.title(group));
        LinearLayout content = dialog.findViewById(R.id.stepRecordContent);
        GuideRecordDialog records = new GuideRecordDialog(content, session);
        if (filesOnly) {
            records.attachments(group == 7 ? CompanionSessionArtifactUploadPolicy.PAYMENT_EVIDENCE
                    : CompanionSessionArtifactUploadPolicy.PRESCRIPTION_IMAGE, fileTitle);
        } else {
            records.bind(group, request, fallback, null, mode == Mode.MANAGER);
        }
        LifecycleEventObserver observer = (host, event) -> {
            if (event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_DESTROY) dialog.dismiss();
        };
        owner.getLifecycle().addObserver(observer);
        dialog.setOnDismissListener(ignored -> owner.getLifecycle().removeObserver(observer));
        dialog.show();
        dialog.getWindow().setLayout(-1, -1);
    }

    public static void bindReadOnly(LinearLayout body, int group, AppointmentRequest request,
                                    CompanionSession session, UserRole viewer) {
        if (group < 1 || group > 9 || request == null || session == null || request.getId() == null
                || !request.getId().equals(session.getAppointmentRequestId())) return;
        new GuideRecordDialog(body, session).bind(group, request, "", new StepRecordCards(body), viewer == UserRole.MANAGER);
    }

    private void bind(int group, AppointmentRequest request, String fallback, StepRecordCards cards, boolean allowPrivateNotes) {
        int heading = switch (group) {
            case 1 -> cards == null ? GuideDisplayGroups.title(group) : R.string.record_met;
            case 2 -> cards == null ? GuideDisplayGroups.title(group) : R.string.record_destination_arrived;
            case 3 -> R.string.step_records_wait;
            case 4 -> R.string.step_records_health;
            case 6 -> R.string.step_records_answers;
            case 7 -> R.string.step_records_payment;
            case 8 -> cards == null ? R.string.step_records_medication : R.string.record_prescription_title;
            case 9 -> cards == null ? GuideDisplayGroups.title(group) : R.string.record_returned;
            default -> GuideDisplayGroups.title(group);
        };
        TextView header = DetailViews.text(body, context.getText(heading), R.style.FinalGuideHeading);
        header.setGravity(Gravity.CENTER);
        DetailViews.space(body, 26);
        int before = body.getChildCount();
        switch (group) {
            case 1 -> {
                if (cards != null) cards.meeting(request, false);
                else {
                    entry(R.string.step_records_patient, request.getPatientName());
                    entry(R.string.step_records_meeting, request.getMeetingPlace());
                }
            }
            case 2 -> {
                if (cards != null) cards.hospital(request);
                else entry(R.string.step_records_destination, join(request.getHospitalName(), request.getDepartmentName()));
            }
            case 3 -> {
                String waiting = join(notes.get("RECEPTION_QUEUE"), notes.get("LEGACY_CORE_RECEPTION"));
                if (cards == null || !cards.reception(waiting)) entry(R.string.step_records_wait, waiting);
            }
            case 4 -> {
                String values = notes.get("VITALS_CHECK");
                if (cards == null || !cards.vitals(values)) vitals(values);
            }
            case 5 -> {
                if (cards != null) {
                    cards.patient(request);
                    entry(R.string.record_visit_instructions, request.getSpecialNotes());
                    entry(R.string.step_records_previous_medication, request.getMedicationSummary());
                }
                questions(request);
            }
            case 6 -> {
                entry(R.string.step_records_patient, request.getPatientName());
                entry(R.string.step_records_destination, join(request.getHospitalName(), request.getDepartmentName()));
                if (allowPrivateNotes) entry(R.string.step_records_private, join(notes.get("CONSULTATION_SUPPORT"),
                        notes.get("LEGACY_CORE_CONSULTATION")));
                questions(request);
                entry(R.string.step_records_answers, notes.get("CONSULTATION_SUMMARY"));
            }
            case 7 -> {
                attachments(CompanionSessionArtifactUploadPolicy.PAYMENT_EVIDENCE, R.string.step_records_payment);
                entry(R.string.step_records_payment, join(notes.get("PAYMENT_EVIDENCE"), notes.get("LEGACY_CORE_PAYMENT")));
            }
            case 8 -> {
                attachments(CompanionSessionArtifactUploadPolicy.PRESCRIPTION_IMAGE, R.string.step_records_prescription);
                MedicationRecordCards medication = new MedicationRecordCards(body);
                medication.previous(request.getMedicationSummary());
                medication.confirmed(session.getMedicationNote());
                medication.receipt(notes.get("PHARMACY_ROUTE"), notes.getReceivedAtMillis());
                entry(R.string.step_records_pharmacy, session.getPharmacySummary());
            }
            case 9 -> {
                if (cards != null) cards.meeting(request, true);
                else entry(R.string.step_records_meeting, request.getMeetingPlace());
                entry(R.string.step_records_condition, SessionRecordText.condition(context, notes.getFinalCondition()));
            }
            case 10 -> {
                if (allowPrivateNotes) entry(R.string.final_guide_journal, session.getManagerJournal());
            }
        }
        if (before == body.getChildCount()) {
            String message = fallback == null || fallback.isEmpty() ? context.getString(R.string.step_records_empty) : fallback;
            DetailViews.muted(DetailViews.text(body, message, R.style.FinalProfileBody));
        }
    }

    private void attachments(String purpose, int label) {
        for (var item : session.getArtifacts(purpose)) {
            new GuideEvidencePreview(body, session.getRealtimeSessionId(), item, label);
            DetailViews.space(body, 18);
        }
    }

    private void vitals(String note) {
        ManagerGuideVitalsDraft draft = ManagerGuideVitalsDraft.parse(note);
        if (!draft.structured) {
            entry(R.string.step_records_health, note);
            return;
        }
        if (!draft.systolic.isEmpty() || !draft.diastolic.isEmpty()) {
            entry(R.string.guide_vitals_blood_pressure,
                    context.getString(R.string.step_records_blood, draft.systolic, draft.diastolic));
        }
        if (!draft.heartRate.isEmpty()) entry(R.string.guide_vitals_heart_rate,
                context.getString(R.string.step_records_pulse, draft.heartRate));
        if (!draft.weight.isEmpty()) entry(R.string.guide_vitals_weight,
                context.getString(R.string.step_records_weight, draft.weight));
    }

    private void questions(AppointmentRequest request) {
        if (request.getCareDetails() == null) return;
        var questions = request.getCareDetails().questions();
        StringBuilder values = new StringBuilder();
        for (int i = 0; i < questions.size(); i++) {
            if (i != 0) values.append('\n');
            values.append(context.getString(R.string.step_records_question, i + 1, questions.get(i)));
        }
        entry(R.string.step_records_questions, values.toString());
    }

    private void entry(int label, String value) {
        if (value == null || value.trim().isEmpty()) return;
        DetailViews.text(body, context.getText(label), R.style.FinalSettingsLabel);
        DetailViews.space(body, 8);
        TextView record = DetailViews.text(body, value, R.style.FinalProfileBody);
        record.setBackgroundResource(R.drawable.bg_final_guide_input);
        int space = DetailViews.dp(context, 16);
        record.setPadding(space, space, space, space);
        record.setSaveEnabled(false);
        DetailViews.space(body, 24);
    }

    private static String join(String a, String b) {
        if (a == null || a.isEmpty()) return b;
        return b == null || b.isEmpty() || b.equals(a) ? a : a + "\n" + b;
    }
}
