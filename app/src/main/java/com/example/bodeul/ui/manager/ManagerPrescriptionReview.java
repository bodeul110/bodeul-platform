package com.example.bodeul.ui.manager;

import android.app.Dialog;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.ViewTreeLifecycleOwner;

import com.example.bodeul.R;
import com.example.bodeul.data.CompanionSessionArtifactUploadPolicy;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.coreapi.CoreApiEvidenceReader;
import com.example.bodeul.domain.model.CompanionSession;
import com.example.bodeul.domain.model.CompanionSessionArtifact;
import com.example.bodeul.domain.model.ManagerDashboard;
import com.example.bodeul.ui.common.DetailViews;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;
import java.util.function.Supplier;

/** 현재 담당자와 사진을 다시 확인한 뒤 입력 칸만 수정한다. 메모 저장과 단계 완료는 별도다. */
final class ManagerPrescriptionReview {
    interface Reader {
        void load(String sessionId, CompanionSessionArtifact artifact, int page,
                  RepositoryCallback<CoreApiEvidenceReader.Image> callback);
    }

    private final View button;
    private final TextView hint;
    private final EditText note;
    private final Supplier<String> manager;
    private final Reader reader;
    private ManagerDashboard dashboard;
    private Dialog dialog;
    private String current;
    private boolean enabled;

    ManagerPrescriptionReview(View root, EditText note, Supplier<String> manager, Reader reader) {
        this.note = note;
        this.manager = manager;
        this.reader = reader;
        button = root.findViewById(R.id.buttonGuideReadPrescription);
        hint = root.findViewById(R.id.guidePrescriptionDisclosure);
        button.setOnClickListener(ignored -> choose());
    }

    void bind(ManagerDashboard value) {
        dashboard = value;
        String identity = identity();
        if (identity == null || !identity.equals(current)) dismiss();
        current = identity;
        button.setVisibility(identity == null ? View.GONE : View.VISIBLE);
        hint.setText(identity == null ? R.string.guide_medication_prescription_disclaimer : R.string.guide_prescription_hint);
    }

    void setEnabled(boolean enabled) {
        this.enabled = enabled;
        button.setEnabled(enabled);
        if (!enabled) dismiss();
    }

    void dismiss() {
        if (dialog != null) dialog.dismiss();
        dialog = null;
    }

    private String identity() {
        if (!com.example.bodeul.BuildConfig.INTEGRATED_PREVIEW || dashboard == null || dashboard.getAppointmentRequest() == null) return null;
        var session = dashboard.getSession();
        String id = manager.get();
        if (id == null || id.isEmpty() || session == null || !id.equals(session.getManagerUserId())
                || !"MEDICATION_CONFIRMATION".equals(session.getCurrentStepCode())
                || session.getRealtimeSessionId() == null || session.getRealtimeSessionId().isEmpty()
                || session.getAppointmentRequestId() == null
                || !session.getAppointmentRequestId().equals(dashboard.getAppointmentRequest().getId())) return null;
        var attachments = files(session);
        if (attachments.isEmpty()) return null;
        StringBuilder key = new StringBuilder(session.getRealtimeSessionId()).append(':').append(id);
        for (var item : attachments) key.append(':').append(item.getId()).append(':').append(item.getCreatedAtMillis());
        return key.toString();
    }

    private static List<CompanionSessionArtifact> files(CompanionSession session) {
        return session.getArtifacts(CompanionSessionArtifactUploadPolicy.PRESCRIPTION_IMAGE);
    }

    private boolean valid() {
        var host = ViewTreeLifecycleOwner.get(button);
        return enabled && current != null && current.equals(identity()) && button.isShown() && host != null
                && host.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED);
    }

    private void choose() {
        if (!valid() || dialog != null) return;
        var session = dashboard.getSession();
        var photos = files(session);
        if (photos.size() == 1) {
            open(session, photos.get(0));
            return;
        }
        String[] items = new String[photos.size()];
        for (int i = 0; i < photos.size(); i++) {
            items[i] = button.getContext().getString(R.string.guide_prescription_choose, i + 1);
        }
        dialog = new MaterialAlertDialogBuilder(button.getContext())
                .setTitle(R.string.guide_prescription_choose_title)
                .setItems(items, (source, index) -> {
                    if (dialog != source || !valid()) return;
                    source.dismiss();
                    open(session, photos.get(index));
                }).setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener(source -> { if (source == dialog) dialog = null; }).show();
    }

    private void open(CompanionSession session, CompanionSessionArtifact photo) {
        var sheet = new Dialog(button.getContext(), R.style.Theme_Bodeul_SurfaceWindow);
        dialog = sheet;
        sheet.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        sheet.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        sheet.setContentView(R.layout.dialog_step_records);
        sheet.findViewById(R.id.stepRecordBack).setOnClickListener(v -> sheet.dismiss());
        ((TextView) sheet.findViewById(R.id.stepRecordTitle)).setText(R.string.final_guide_group_8);
        LinearLayout body = sheet.findViewById(R.id.stepRecordContent);
        var title = DetailViews.text(body, body.getContext().getText(R.string.guide_prescription_read_title),
                R.style.FinalGuideHeading);
        title.setGravity(Gravity.CENTER);
        DetailViews.space(body, 16);
        var image = new androidx.appcompat.widget.AppCompatImageView(body.getContext());
        image.setContentDescription(body.getContext().getString(R.string.step_records_prescription));
        image.setSaveEnabled(false);
        image.setAdjustViewBounds(true);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        body.addView(image, -1, -2);
        var status = DetailViews.text(body, body.getContext().getText(R.string.step_records_loading),
                R.style.FinalGuideHelper);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        sheet.setOnDismissListener(source -> {
            if (source == dialog) dialog = null;
            image.setImageDrawable(null);
            body.removeAllViews();
        });
        sheet.show();
        sheet.getWindow().setLayout(-1, -1);
        reader.load(session.getRealtimeSessionId(), photo, 0, new RepositoryCallback<>() {
            @Override public void onSuccess(CoreApiEvidenceReader.Image data) {
                if (dialog != sheet || !valid()) {
                    data.bitmap().recycle();
                    sheet.dismiss();
                    return;
                }
                image.setImageBitmap(data.bitmap());
                if (!KoreanDocumentReader.available()) {
                    status.setText(R.string.guide_prescription_manual_entry);
                    edit(body, sheet, null);
                    return;
                }
                status.setText(R.string.guide_photo_reading);
                KoreanDocumentReader.read(data.bitmap(), PrescriptionLines::extract).addOnCompleteListener(task -> {
                    if (dialog != sheet || !valid()) {
                        sheet.dismiss();
                        return;
                    }
                    List<String> lines = task.isSuccessful() ? task.getResult() : null;
                    status.setText(lines == null || lines.isEmpty()
                            ? R.string.guide_prescription_manual : R.string.guide_prescription_check);
                    edit(body, sheet, lines);
                });
            }

            @Override public void onError(String message) {
                if (dialog == sheet && valid()) status.setText(message);
            }
        });
    }

    private void edit(LinearLayout body, Dialog sheet, List<String> lines) {
        var context = body.getContext();
        var cards = new MedicationRecordCards(body);
        DetailViews.space(body, 18);
        cards.previous(dashboard.getAppointmentRequest().getMedicationSummary());
        DetailViews.text(body, context.getText(R.string.guide_prescription_added), R.style.FinalGuideSection);
        DetailViews.space(body, 10);
        var edit = new androidx.appcompat.widget.AppCompatEditText(context);
        edit.setId(R.id.prescriptionReviewText);
        edit.setHint(R.string.guide_prescription_edit);
        edit.setSaveEnabled(false);
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        int options = EditorInfo.IME_FLAG_NO_EXTRACT_UI;
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            options |= EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
            edit.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        }
        edit.setImeOptions(options);
        edit.setGravity(Gravity.TOP | Gravity.START);
        edit.setMinLines(3);
        edit.setBackgroundResource(R.drawable.bg_final_guide_input);
        int p = DetailViews.dp(context, 12);
        edit.setPadding(p, p, p, p);
        if (lines != null) edit.setText(android.text.TextUtils.join("\n", lines));
        body.addView(edit, -1, -2);
        DetailViews.space(body, 16);
        var notes = dashboard.getSession().getStepNotes();
        cards.receipt(notes.get("PHARMACY_ROUTE"), notes.getReceivedAtMillis());
        Button confirm = DetailViews.action(body, R.string.guide_prescription_append, () -> {
            if (dialog != sheet || !valid()) {
                sheet.dismiss();
                return;
            }
            String checked = edit.getText().toString().trim();
            if (checked.isEmpty()) {
                edit.setError(context.getText(R.string.guide_prescription_edit));
                return;
            }
            String updated = PrescriptionLines.append(note.getText().toString(), checked);
            if (updated.length() > 4000) {
                edit.setError(context.getText(R.string.guide_prescription_overflow));
                return;
            }
            note.setText(updated);
            sheet.dismiss();
            note.post(() -> {
                if (!valid()) return;
                note.requestFocus();
                note.setSelection(note.length());
                Toast.makeText(context, R.string.guide_prescription_confirm_save, Toast.LENGTH_LONG).show();
            });
        });
        confirm.setId(R.id.prescriptionReviewApply);
    }
}
