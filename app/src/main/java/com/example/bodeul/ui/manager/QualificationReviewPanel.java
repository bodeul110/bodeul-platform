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
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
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
        ImageView image = new ImageView(page);
        image.setImageBitmap(viewing ? saved.image() : sample);
        image.setAdjustViewBounds(true);
        image.setMaxHeight(DetailViews.dp(page, 190));
        var sheet = new MaterialAlertDialogBuilder(page).setTitle(title.getText())
                .setView(image).setNegativeButton(android.R.string.cancel, null)
                .setMessage(viewing ? R.string.optional_review_delete : R.string.optional_review_confirm)
                .setPositiveButton(viewing ? R.string.optional_review_remove : R.string.optional_review_send, (d, w) -> {
                    if (!enabled || expected != generation || (!viewing && sample != draft.store.get(kind))) return;
                    repository.submitQualificationReview(owner, kind, version, sample, request(true));
                }).create();
        dialog = sheet;
        sheet.setOnDismissListener(d -> { if (dialog == sheet) dialog = null; });
        if (sheet.getWindow() != null) sheet.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        sheet.show();
    }
}
