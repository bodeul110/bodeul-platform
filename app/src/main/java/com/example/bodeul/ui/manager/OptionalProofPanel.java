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
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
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
        var sheet = new MaterialAlertDialogBuilder(page).setTitle(title.getText())
                .setMessage(R.string.optional_proof_notice)
                .setNegativeButton(android.R.string.cancel, (d, w) -> { if (confirm) draft.clearSelection(); })
                .setOnCancelListener(d -> { if (confirm) draft.clearSelection(); });
        if (image != null) {
            ImageView preview = new ImageView(page);
            preview.setImageBitmap(image);
            preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
            preview.setAdjustViewBounds(true);
            preview.setMaxHeight(DetailViews.dp(page, 240));
            sheet.setView(preview);
        }
        if (confirm) {
            sheet.setPositiveButton(R.string.optional_proof_apply, (d, w) -> {
                if (ready && draft.store == expected && draft.slot == kind && image == draft.pending) draft.persist(kind, image);
                else draft.clearSelection();
            });
        } else {
            if (image != null) sheet.setNeutralButton(reviews.hasCopy(kind)
                    ? R.string.optional_review_local_remove : R.string.optional_proof_remove, (d, w) -> {
                if (ready && draft.store == expected) draft.persist(kind, null);
            });
            sheet.setPositiveButton(image == null ? R.string.portrait_choose : R.string.optional_proof_change, (d, w) -> {
                if (!ready || draft.store != expected) return;
                draft.choose(kind);
                try { picker.launch("image/*"); }
                catch (android.content.ActivityNotFoundException missing) {
                    draft.clearSelection();
                    draft.failed = true;
                }
            });
        }
        var shown = sheet.create();
        dialog = shown;
        shown.setOnDismissListener(d -> {
            if (dialog == d) { dialog = null; if (ready) refresh(); }
        });
        if (shown.getWindow() != null) shown.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        shown.show();
    }
}
