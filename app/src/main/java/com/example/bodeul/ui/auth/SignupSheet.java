package com.example.bodeul.ui.auth;

import android.app.Activity;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.SignupTerm;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.EnumMap;
import java.util.EnumSet;

final class SignupSheet {
    private final BottomSheetDialog dialog;
    private final SignupViewModel model;
    private final EnumMap<SignupTerm, CheckBox> rows = new EnumMap<>(SignupTerm.class);
    private final TextView submit;
    private final CheckBox all;
    private final boolean done;

    SignupSheet(Activity host, SignupViewModel model, Runnable register, Runnable finish) {
        this.model = model;
        done = model.step.getValue() == SignupViewModel.Step.COMPLETE;
        dialog = new BottomSheetDialog(host, R.style.FinalDocumentSheetTheme);
        View root = host.getLayoutInflater().inflate(R.layout.sheet_phone_signup,
                new android.widget.FrameLayout(host), false);
        dialog.setContentView(root);
        dialog.getBehavior().setShouldRemoveExpandedCorners(false);
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        LinearLayout terms = root.findViewById(R.id.signupTerms);
        terms.setVisibility(done ? View.GONE : View.VISIBLE);
        root.findViewById(R.id.signupTermsTitle).setVisibility(terms.getVisibility());
        root.findViewById(R.id.signupComplete).setVisibility(done ? View.VISIBLE : View.GONE);
        root.findViewById(R.id.signupHandle).setVisibility(done ? View.VISIBLE : View.GONE);
        root.findViewById(R.id.signupClose).setOnClickListener(v -> {
            if (!model.busy()) dialog.cancel();
        });
        dialog.setOnCancelListener(d -> {
            if (done) finish.run();
            else model.back();
        });
        all = root.findViewById(R.id.signupAll);
        submit = root.findViewById(R.id.signupSubmit);
        submit.setOnClickListener(v -> {
            if (done) finish.run();
            else register.run();
        });
        if (done) {
            TextView message = root.findViewById(R.id.signupMessage);
            if (model.error != 0) message.setText(model.error);
            else if (com.example.bodeul.BuildConfig.INTEGRATED_PREVIEW) message.setText(R.string.preview_signup_success);
            submit.setText(R.string.signup_confirm);
        } else {
            all.setOnClickListener(v -> {
                if (all.isChecked()) model.accepted.addAll(EnumSet.allOf(SignupTerm.class));
                else model.accepted.clear();
                update();
            });
            for (SignupTerm term : SignupTerm.values()) addChoice(host, terms, term);
        }
        update();
        dialog.show();
    }

    private void addChoice(Activity host, LinearLayout parent, SignupTerm term) {
        View row = host.getLayoutInflater().inflate(R.layout.item_signup_term, parent, false);
        String title = host.getString(label(term));
        String prefix = host.getString(term.required ? R.string.signup_required : R.string.signup_optional);
        SpannableString text = new SpannableString(prefix + "  " + title);
        text.setSpan(new ForegroundColorSpan(host.getColor(term.required
                ? R.color.final_text_accent_accessible : R.color.final_text_secondary)),
                0, prefix.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        CheckBox choice = row.findViewById(R.id.signupChoice);
        choice.setText(text);
        choice.setOnClickListener(v -> {
            if (choice.isChecked()) model.accepted.add(term);
            else model.accepted.remove(term);
            update();
        });
        rows.put(term, choice);
        View detail = row.findViewById(R.id.signupDetail);
        detail.setContentDescription(host.getString(R.string.signup_details, title));
        detail.setOnClickListener(v -> new MaterialAlertDialogBuilder(host)
                .setTitle(title).setMessage(host.getString(R.string.preview_term_detail,
                        host.getString(com.example.bodeul.ui.profile.PreviewTerms.detail(term))))
                .setPositiveButton(R.string.signup_confirm, null).show());
        parent.addView(row);
    }

    void update() {
        if (done) return;
        boolean enabled = !model.busy();
        dialog.setCancelable(enabled);
        all.setEnabled(enabled);
        all.setChecked(model.accepted.size() == rows.size());
        rows.forEach((term, view) -> {
            view.setEnabled(enabled);
            view.setChecked(model.accepted.contains(term));
        });
        submit.setEnabled(enabled && SignupTerm.requiredAccepted(model.accepted));
        submit.setText(enabled ? R.string.signup_submit : R.string.signup_busy);
    }

    void dismiss() { dialog.dismiss(); }

    private static int label(SignupTerm term) {
        switch (term) {
            case PRIVACY: return R.string.signup_privacy;
            case SERVICE: return R.string.signup_terms;
            case SENSITIVE: return R.string.signup_sensitive;
            case LOCATION: return R.string.signup_location;
            case COLLECTION: return R.string.signup_collection;
            case PROMOTIONS: return R.string.signup_promotions;
            default: throw new IllegalStateException();
        }
    }
}
