package com.example.bodeul.ui.manager;

import android.app.Dialog;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.lifecycle.ViewModelProvider;
import com.example.bodeul.R;
import com.example.bodeul.data.QualificationSamples;
import com.example.bodeul.data.QualificationSamples.Kind;
import com.example.bodeul.ui.common.DetailViews;
import java.util.EnumMap;

/** 검수 전용 추가 서류는 기본 심사 요청 버튼과 완전히 분리한다. */
final class OptionalProofPanel {
    private final AppCompatActivity page;
    private final OptionalProofDraft draft;
    private final ActivityResultLauncher<String> picker;
    private final EnumMap<Kind, View> slots = new EnumMap<>(Kind.class);
    private final View card;
    private final QualificationReviewPanel reviews;
    private Dialog dialog;
    private boolean ready;

    OptionalProofPanel(AppCompatActivity page, com.example.bodeul.data.ManagerRepository repository) {
        this.page = page;
        draft = new ViewModelProvider(page).get(OptionalProofDraft.class);
        picker = page.registerForActivityResult(new ActivityResultContracts.GetContent(), draft::picked);
        card = page.findViewById(R.id.optionalProofCard);
        add(Kind.CARE, R.id.optionalCare, R.string.optional_proof_care);
        add(Kind.PRIVATE, R.id.optionalPrivate, R.string.optional_proof_private);
        add(Kind.DEMENTIA, R.id.optionalDementia, R.string.optional_proof_dementia);
        reviews = new QualificationReviewPanel(page, repository, slots, draft);
        draft.changes.observe(page, ignored -> refresh());
        page.getLifecycle().addObserver((LifecycleEventObserver) (owner, event) -> {
            if (event == Lifecycle.Event.ON_RESUME) refresh();
            if (event == Lifecycle.Event.ON_STOP) hide();
        });
    }

    private void add(Kind kind, int rootId, int label) {
        LinearLayout container = page.findViewById(R.id.optionalProofItems);
        View item = page.getLayoutInflater().inflate(R.layout.item_optional_manager_proof, container, false);
        item.setId(rootId);
        ((TextView) item.findViewById(R.id.optionalProofLabel)).setText(label);
        item.findViewById(R.id.optionalProofSelect).setOnClickListener(v -> {
            if (!ready || dialog != null || draft.busy || draft.slot != null) return;
            show(kind);
        });
        View reuse = item.findViewById(R.id.optionalSignupDraft);
        reuse.setContentDescription(page.getString(R.string.signup_optional_reuse_label, page.getText(label)));
        reuse.setOnClickListener(v -> {
            if (!ready || dialog != null || draft.busy || draft.slot != null || draft.store == null
                    || draft.store.get(kind) != null || !draft.signupAvailable(kind)) return;
            draft.useSignup(kind);
            refresh();
        });
        slots.put(kind, item);
        container.addView(item);
    }

    void bind(String uid, boolean enabled) {
        if (uid == null) { hide(); return; }
        draft.bind(uid);
        ready = enabled;
        reviews.bind(uid, enabled);
        card.setVisibility(View.VISIBLE);
        refresh();
    }

    private void hide() {
        ready = false;
        reviews.clear();
        if (dialog != null) dialog.dismiss();
        card.setVisibility(View.GONE);
        for (View slot : slots.values()) ((ImageView) slot.findViewById(R.id.optionalProofPhoto)).setImageDrawable(null);
    }

    private void refresh() {
        if (draft.store == null) return;
        reviews.render();
        for (var entry : slots.entrySet()) {
            View item = entry.getValue();
            var image = draft.store.get(entry.getKey());
            ImageView thumbnail = item.findViewById(R.id.optionalProofPhoto);
            if (image == null) thumbnail.setImageDrawable(null);
            else thumbnail.setImageBitmap(image);
            item.findViewById(R.id.optionalProofEmpty).setVisibility(image == null ? View.VISIBLE : View.GONE);
            View button = item.findViewById(R.id.optionalProofSelect);
            CharSequence title = ((TextView) item.findViewById(R.id.optionalProofLabel)).getText();
            button.setContentDescription(page.getString(image == null ? R.string.optional_proof_add : R.string.optional_proof_view, title));
            button.setEnabled(ready && !draft.busy && draft.slot == null);
            View reuse = item.findViewById(R.id.optionalSignupDraft);
            reuse.setVisibility(image == null && draft.signupAvailable(entry.getKey()) ? View.VISIBLE : View.GONE);
            reuse.setEnabled(button.isEnabled());
        }
        if (!ready || dialog != null || !page.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) return;
        if (draft.failed) {
            draft.failed = false;
            Toast.makeText(page, R.string.manager_signup_image_error, Toast.LENGTH_LONG).show();
        }
        if (draft.storageError) {
            draft.storageError = false;
            Toast.makeText(page, R.string.optional_proof_storage_error, Toast.LENGTH_LONG).show();
        }
        if (draft.pending != null) show(draft.slot);
    }

    private void show(Kind kind) {
        QualificationSamples expected = draft.store;
        boolean confirm = draft.pending != null;
        var image = confirm ? draft.pending : expected.get(kind);
        TextView title = slots.get(kind).findViewById(R.id.optionalProofLabel);
        var sheet = QualificationSheets.sheet(page, R.layout.sheet_qualification_preview);
        sheet.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        TextView heading = sheet.findViewById(R.id.qualificationPreviewTitle);
        heading.setText(title.getText());
        androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
        ((TextView) sheet.findViewById(R.id.qualificationPreviewHint)).setText(R.string.optional_proof_notice);
        ImageView preview = sheet.findViewById(R.id.qualificationPreviewImage);
        preview.setVisibility(image == null ? View.GONE : View.VISIBLE);
        preview.getLayoutParams().height = DetailViews.dp(page, 160);
        preview.setImageBitmap(image);

        sheet.findViewById(R.id.qualificationPreviewClose).setOnClickListener(v -> sheet.cancel());
        sheet.setOnCancelListener(d -> {
            if (confirm && draft.store == expected && draft.slot == kind && draft.pending == image) draft.clearSelection();
        });
        TextView secondary = sheet.findViewById(R.id.qualificationPreviewReplace);
        secondary.setVisibility(image != null ? View.VISIBLE : View.GONE);
        secondary.setText(confirm ? android.R.string.cancel : reviews.hasCopy(kind)
                ? R.string.optional_review_local_remove : R.string.optional_proof_remove);
        secondary.setOnClickListener(v -> {
            if (confirm) { sheet.cancel(); return; }
            if (!ready || draft.store != expected || image == null || expected.get(kind) != image) return;
            draft.persist(kind, null);
            sheet.dismiss();
        });
        TextView primary = sheet.findViewById(R.id.qualificationPreviewSave);
        primary.setText(confirm ? R.string.optional_proof_apply
                : image == null ? R.string.portrait_choose : R.string.optional_proof_change);
        primary.setOnClickListener(v -> {
            if (!ready || draft.store != expected || draft.busy || !sheet.isShowing()) return;
            if (confirm) {
                if (draft.slot != kind || image != draft.pending) return;
                draft.persist(kind, image);
                sheet.dismiss();
            } else {
                draft.choose(kind);
                sheet.dismiss();
                try { picker.launch("image/*"); }
                catch (android.content.ActivityNotFoundException | SecurityException missing) {
                    draft.pickFailed();
                }
            }
        });
        dialog = sheet;
        sheet.setOnDismissListener(d -> {
            preview.setImageDrawable(null);
            if (dialog == d) { dialog = null; if (ready) refresh(); }
        });
        sheet.show();
    }
}
