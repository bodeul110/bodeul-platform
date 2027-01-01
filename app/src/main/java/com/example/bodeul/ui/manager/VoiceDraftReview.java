package com.example.bodeul.ui.manager;

import android.app.Activity;
import android.text.TextUtils;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.VoiceDraft;
import com.example.bodeul.ui.common.DialogContent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/** 분석 근거와 작업 중인 값을 함께 보여주고, 명시적으로 반영할 때만 기존 폼을 수정한다. */
final class VoiceDraftReview {
    private final Activity activity;
    private final View view;
    private final List<Field> fields = new ArrayList<>();

    VoiceDraftReview(Activity activity, VoiceDraft draft, String step) {
        this.activity = activity;
        view = DialogContent.inflate(activity.getLayoutInflater(), R.layout.dialog_voice_review);
        view.findViewById(R.id.voiceSpeakerWarning).setVisibility(
                draft.speakerReviewNeeded ? View.VISIBLE : View.GONE);
        LinearLayout evidence = view.findViewById(R.id.voiceEvidence);
        evidence.setVisibility(draft.evidence.isEmpty() ? View.GONE : View.VISIBLE);
        for (VoiceDraft.Evidence item : draft.evidence) {
            View row = activity.getLayoutInflater().inflate(R.layout.item_voice_evidence, evidence, false);
            TextView headline = row.findViewById(R.id.voiceHeadline);
            TextView quote = row.findViewById(R.id.voiceQuote);
            headline.setText(item.summary());
            quote.setText(item.quote());
            headline.setOnClickListener(v -> {
                boolean open = quote.getVisibility() != View.VISIBLE;
                quote.setVisibility(open ? View.VISIBLE : View.GONE);
                headline.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0,
                        open ? R.drawable.bodeul_final_booking_dropdown_up
                                : R.drawable.bodeul_final_booking_dropdown_down, 0);
            });
            evidence.addView(row);
        }
        TextView button = view.findViewById(R.id.voiceToggleTranscript);
        TextView transcript = view.findViewById(R.id.voiceTranscript);
        button.setVisibility(draft.transcript.isEmpty() ? View.GONE : View.VISIBLE);
        button.setOnClickListener(v -> {
            boolean show = transcript.getVisibility() != View.VISIBLE;
            transcript.setText(show ? TextUtils.join("\n", draft.transcript) : "");
            transcript.setVisibility(show ? View.VISIBLE : View.GONE);
            button.setText(show ? R.string.voice_hide_transcript : R.string.voice_transcript);
        });
        if ("MANAGER_JOURNAL".equals(step)) {
            add(R.id.inputReportTreatment, R.string.voice_treatment, draft.treatment, 4000);
            add(R.id.inputReportMedicationName, R.string.voice_medication_name, draft.medicationName, 500);
            add(R.id.inputReportMedicationChangeSummary, R.string.voice_changes, draft.changes, 2000);
            add(R.id.inputReportMedicationScheduleNote, R.string.voice_schedule, draft.schedule, 2000);
            add(R.id.inputMedicationNote, R.string.voice_medication, draft.medication, 4000);
            add(R.id.inputNextVisit, R.string.voice_visit, draft.nextVisit, 200);
        } else {
            add("CONSULTATION_SUPPORT".equals(step)
                    ? R.id.inputGuideConsultationFieldNote : R.id.inputGuideSummaryNote,
                    R.string.voice_treatment, draft.treatment, 2000);
        }
    }

    private void add(int destination, int title, String suggestion, int limit) {
        LinearLayout group = view.findViewById(R.id.voiceReviewFields);
        View item = activity.getLayoutInflater().inflate(R.layout.item_voice_review_field, group, false);
        TextView label = item.findViewById(R.id.voiceFieldLabel);
        TextView source = item.findViewById(R.id.voiceFieldSource);
        EditText editor = item.findViewById(R.id.voiceFieldEdit);
        EditText target = activity.findViewById(destination);
        editor.setId(View.generateViewId());
        label.setLabelFor(editor.getId());
        label.setText(title);
        String original = target.getText().toString();
        source.setVisibility(!original.trim().isEmpty() && !suggestion.isEmpty()
                && !original.equals(suggestion) ? View.VISIBLE : View.GONE);
        source.setText(suggestion);
        editor.setText(original.trim().isEmpty() ? suggestion : original);
        fields.add(new Field(target, original, editor, limit));
        group.addView(item);
    }

    AlertDialog show(BooleanSupplier current, Runnable applied) {
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setView(view)
                .setPositiveButton(R.string.voice_apply, null)
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!current.getAsBoolean()) {
                dialog.dismiss();
                return;
            }
            for (Field field : fields) {
                if (!field.original.equals(field.target.getText().toString())) {
                    field.editor.setError(activity.getString(R.string.voice_stale));
                    field.editor.requestFocus();
                    return;
                }
                if (field.editor.length() > field.limit) {
                    field.editor.setError(activity.getString(R.string.voice_too_long, field.limit));
                    field.editor.requestFocus();
                    return;
                }
            }
            for (Field field : fields) field.target.setText(field.editor.getText().toString());
            dialog.dismiss();
            applied.run();
        });
        return dialog;
    }

    private record Field(EditText target, String original, EditText editor, int limit) {}
}
