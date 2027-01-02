package com.example.bodeul.ui.manager;

import android.app.Dialog;
import android.graphics.Bitmap;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.example.bodeul.R;
import com.example.bodeul.data.ManagerRepository;
import com.example.bodeul.data.QualificationReview;
import com.example.bodeul.data.QualificationReview.Status;
import com.example.bodeul.data.QualificationSamples.Kind;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.ui.common.DetailViews;
import com.example.bodeul.ui.common.FinalActionDialog;
import java.util.EnumMap;
import java.util.List;

/** 기기 초안과 서버의 제출본은 서로 다른 자료다. 자동 재전송하지 않고 서버 버전으로만 교체한다. */
final class QualificationReviewPanel {
    private final AppCompatActivity page;
    private final ManagerRepository repository;
    private final EnumMap<Kind, View> rows;
    private final EnumMap<Kind, QualificationReview> records = new EnumMap<>(Kind.class);
    private final OptionalProofDraft draft;
    private String owner;
    private int generation;
    private boolean enabled;
    private boolean loading;
    private boolean error;
    private Dialog dialog;

    QualificationReviewPanel(AppCompatActivity page, ManagerRepository repository,
                             EnumMap<Kind, View> rows, OptionalProofDraft draft) {
        this.page = page;
        this.repository = repository;
        this.rows = rows;
        this.draft = draft;
    }

    void bind(String uid, boolean ready) {
        if (!repository.isManagerProfileEnabled()) {
            clear();
            for (View row : rows.values()) {
                row.findViewById(R.id.optionalReviewStatus).setVisibility(View.GONE);
                row.findViewById(R.id.optionalReviewView).setVisibility(View.GONE);
                row.findViewById(R.id.optionalReviewSend).setVisibility(View.GONE);
            }
            return;
        }
        if (!uid.equals(owner)) {
            clear();
            owner = uid;
            repository.getQualificationReviews(uid, request(false));
        }
        enabled = ready;
        render();
    }

    void clear() {
        generation++;
        owner = null;
        enabled = false;
        loading = false;
        error = false;
        records.clear();
        if (dialog != null) dialog.dismiss();
        dialog = null;
        for (View row : rows.values()) {
            row.findViewById(R.id.optionalReviewView).setOnClickListener(null);
            row.findViewById(R.id.optionalReviewSend).setOnClickListener(null);
        }
    }

    boolean hasCopy(Kind kind) {
        QualificationReview saved = records.get(kind);
        return saved != null && saved.status() != Status.REMOVED;
    }

    private RepositoryCallback<List<QualificationReview>> request(boolean submitted) {
        int attempt = ++generation;
        loading = true;
        error = false;
        render();
        return new RepositoryCallback<>() {
            @Override public void onSuccess(List<QualificationReview> items) {
                if (attempt != generation) return;
                if (items == null) { onError(""); return; }
                records.clear();
                for (QualificationReview item : items) records.put(item.kind(), item);
                loading = false;
                render();
            }
            @Override public void onError(String ignored) {
                if (attempt != generation) return;
                records.clear();
                loading = false;
                error = true;
                render();
                if (submitted) Toast.makeText(page, R.string.optional_review_failure, Toast.LENGTH_LONG).show();
            }
        };
    }

    void render() {
        if (owner == null) return;
        for (Kind kind : Kind.values()) {
            View row = rows.get(kind);
            TextView status = row.findViewById(R.id.optionalReviewStatus);
            TextView view = row.findViewById(R.id.optionalReviewView);
            TextView send = row.findViewById(R.id.optionalReviewSend);
            QualificationReview saved = records.get(kind);
            Bitmap sample = draft.store.get(kind);
            boolean editable = enabled && !loading && !draft.busy && draft.slot == null;
            view.setVisibility(error || hasCopy(kind) ? View.VISIBLE : View.GONE);
            view.setEnabled(editable);
            view.setFocusable(true);
            view.setText(error ? R.string.optional_review_retry : R.string.optional_review_view);
            view.setOnClickListener(v -> {
                if (error) repository.getQualificationReviews(owner, request(false));
                else if (hasCopy(kind)) review(kind, null, true);
            });
            send.setVisibility(sample != null && !error && !loading ? View.VISIBLE : View.GONE);
            send.setEnabled(editable);
            send.setFocusable(true);
            send.setText(hasCopy(kind) ? R.string.optional_review_replace : R.string.optional_review_send);
            send.setOnClickListener(v -> review(kind, sample, false));
            status.setVisibility(error ? View.GONE : View.VISIBLE);
            if (loading) status.setText(R.string.optional_review_busy);
            else if (saved == null) status.setText(R.string.optional_review_empty);
            else {
                int state = switch (saved.status()) {
                    case PENDING -> R.string.optional_review_pending;
                    case APPROVED -> R.string.optional_review_approved;
                    case REJECTED -> R.string.optional_review_rejected;
                    case REMOVED -> R.string.optional_review_removed;
                };
                String label = page.getString(state);
                try {
                    String date = java.time.OffsetDateTime.parse(saved.updatedAt()).atZoneSameInstant(
                            java.time.ZoneId.systemDefault()).toLocalDate().toString();
                    status.setText(page.getString(R.string.optional_review_state, label, date));
                } catch (java.time.format.DateTimeParseException ignored) {
                    status.setText(label);
                }
            }
        }
    }

    private void review(Kind kind, Bitmap sample, boolean viewing) {
        if (owner == null || !enabled || loading || dialog != null) return;
        QualificationReview saved = records.get(kind);
        int expected = generation;
        long version = saved == null ? 0 : saved.version();
        TextView title = rows.get(kind).findViewById(R.id.optionalProofLabel);
        var sheet = QualificationSheets.sheet(page, R.layout.sheet_qualification_preview);
        sheet.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        TextView heading = sheet.findViewById(R.id.qualificationPreviewTitle);
        heading.setText(title.getText());
        heading.setGravity(android.view.Gravity.CENTER);
        androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
        TextView hint = sheet.findViewById(R.id.qualificationPreviewHint);
        TextView state = rows.get(kind).findViewById(R.id.optionalReviewStatus);
        hint.setText(viewing ? state.getText() : page.getText(R.string.optional_review_confirm));
        hint.setGravity(android.view.Gravity.CENTER);
        if (viewing && saved.status() == Status.APPROVED) {
            hint.setTextColor(androidx.core.content.ContextCompat.getColor(page, R.color.final_text_accent_accessible));
        }
        ImageView image = sheet.findViewById(R.id.qualificationPreviewImage);
        image.getLayoutParams().height = DetailViews.dp(page, 150);
        image.setImageBitmap(viewing ? saved.image() : sample);
        sheet.findViewById(R.id.qualificationPreviewClose).setOnClickListener(v -> sheet.cancel());
        android.widget.CompoundButton publish = sheet.findViewById(R.id.qualificationPublish);
        publish.setVisibility(viewing ? View.GONE : View.VISIBLE);
        sheet.findViewById(R.id.qualificationPublishScope).setVisibility(viewing ? View.GONE : View.VISIBLE);
        View replace = sheet.findViewById(R.id.qualificationPreviewReplace);
        replace.setVisibility(viewing && saved.status() == Status.REJECTED ? View.VISIBLE : View.GONE);
        replace.setOnClickListener(v -> {
            sheet.dismiss();
            if (enabled && expected == generation) rows.get(kind).findViewById(R.id.optionalProofSelect).performClick();
        });
        TextView submit = sheet.findViewById(R.id.qualificationPreviewSave);
        submit.setVisibility(viewing ? View.GONE : View.VISIBLE);
        submit.setText(R.string.optional_review_send);
        submit.setOnClickListener(v -> {
            if (!sheet.isShowing() || !enabled || loading || expected != generation || sample != draft.store.get(kind)) return;
            sheet.dismiss();
            repository.submitQualificationReview(owner, kind, version, sample, publish.isChecked(), request(true));
        });
        View remove = sheet.findViewById(R.id.qualificationReviewWithdraw);
        remove.setVisibility(viewing ? View.VISIBLE : View.GONE);
        remove.setOnClickListener(v -> {
            if (!sheet.isShowing() || !enabled || expected != generation) return;
            sheet.dismiss();
            dialog = FinalActionDialog.show(page, R.string.optional_review_remove_title, R.string.optional_review_delete,
                    R.string.optional_review_remove, () -> {
                        if (enabled && expected == generation && !loading) {
                            repository.submitQualificationReview(owner, kind, version, null, false, request(true));
                        }
                    });
            dialog.setOnDismissListener(d -> { if (dialog == d) dialog = null; });
        });
        dialog = sheet;
        sheet.setOnDismissListener(d -> {
            image.setImageDrawable(null);
            if (dialog == sheet) dialog = null;
        });
        sheet.show();
    }
}
