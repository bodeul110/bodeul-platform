package com.example.bodeul.ui.auth;

import android.app.Activity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.data.QualificationSamples.Kind;
import com.example.bodeul.ui.common.DetailViews;

import java.util.EnumMap;
import java.util.function.Consumer;

/** 한 화면에 다음 카드의 일부만 보여 주고, 제스처 없이도 양쪽 서류를 선택할 수 있게 한다. */
final class SignupDocumentCards {
    private final EnumMap<Kind, View> items = new EnumMap<>(Kind.class);
    private final HorizontalScrollView pager;
    private final LinearLayout root;
    private final View keep;
    private final View submit;
    private final LinearLayout keepParent;
    private final LinearLayout submitParent;
    private final boolean pinActions;

    SignupDocumentCards(Activity page, Consumer<Kind> choose, Consumer<Kind> remove) {
        pager = page.findViewById(R.id.signupDocumentPager);
        root = page.findViewById(R.id.signupRoot);
        keep = page.findViewById(R.id.signupKeepDrafts);
        submit = page.findViewById(R.id.signupNext);
        keepParent = (LinearLayout) keep.getParent();
        submitParent = (LinearLayout) submit.getParent();
        var config = page.getResources().getConfiguration();
        pinActions = BuildConfig.INTEGRATED_PREVIEW && config.screenHeightDp >= 500 && config.fontScale < 1.5f;
        View required = page.findViewById(R.id.signupRequiredCard);
        View optional = page.findViewById(R.id.signupOptionalCard);
        pager.addOnLayoutChangeListener((v, left, top, right, bottom, oldL, oldT, oldR, oldB) -> {
            if (right <= left || (right - left) == (oldR - oldL)) return;
            int width = right - left;
            if (BuildConfig.INTEGRATED_PREVIEW) {
                width -= Math.min(DetailViews.dp(page, 45), width / 7);
                resize(optional, width);
            }
            resize(required, width);
        });
        if (!BuildConfig.INTEGRATED_PREVIEW) return;
        optional.setVisibility(View.VISIBLE);
        View toggle = page.findViewById(R.id.signupShowOptional);
        toggle.setVisibility(View.VISIBLE);
        toggle.setOnClickListener(v -> {
            pager.smoothScrollTo(optional.getRight() - pager.getWidth(), 0);
            page.findViewById(R.id.signupScroll).scrollTo(0, 0);
            optional.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED);
        });
        page.findViewById(R.id.signupShowRequired).setOnClickListener(v -> {
            pager.smoothScrollTo(0, 0);
            page.findViewById(R.id.signupScroll).scrollTo(0, 0);
            required.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED);
        });
        LinearLayout container = page.findViewById(R.id.signupOptionalItems);
        for (Kind kind : Kind.values()) {
            View row = page.getLayoutInflater().inflate(R.layout.item_optional_manager_proof, container, false);
            row.setId(switch (kind) {
                case CARE -> R.id.optionalCare;
                case PRIVATE -> R.id.optionalPrivate;
                case DEMENTIA -> R.id.optionalDementia;
            });
            TextView title = row.findViewById(R.id.optionalProofLabel);
            title.setText(switch (kind) {
                case CARE -> R.string.optional_proof_care;
                case PRIVATE -> R.string.optional_proof_private;
                case DEMENTIA -> R.string.optional_proof_dementia;
            });
            ((TextView) row.findViewById(R.id.optionalProofEmpty)).setText(R.string.final_documents_upload);
            row.findViewById(R.id.optionalReviewStatus).setVisibility(View.GONE);
            row.findViewById(R.id.optionalProofSelect).setOnClickListener(v -> choose.accept(kind));
            TextView clear = row.findViewById(R.id.optionalReviewView);
            clear.setText(R.string.optional_proof_remove);
            clear.setContentDescription(page.getString(R.string.signup_optional_remove, title.getText()));
            clear.setOnClickListener(v -> remove.accept(kind));
            container.addView(row, container.getChildCount() - 1);
            items.put(kind, row);
        }
    }

    private static void resize(View card, int width) {
        var params = card.getLayoutParams();
        params.width = width;
        card.setLayoutParams(params);
    }

    private void moveAction(View action, LinearLayout target, int bottom) {
        if (action.getParent() == target) return;
        ((LinearLayout) action.getParent()).removeView(action);
        var params = (LinearLayout.LayoutParams) action.getLayoutParams();
        int side = target == root ? DetailViews.dp(action.getContext(), 15) : 0;
        params.setMargins(side, params.topMargin, side, target == root ? DetailViews.dp(action.getContext(), bottom) : 0);
        target.addView(action, params);
    }

    void bind(SignupViewModel model, boolean visible) {
        // 가로 화면과 큰 글자에서는 스크롤 영역이 사라지지 않도록 하단 동작도 함께 스크롤한다.
        if (pinActions) {
            moveAction(keep, visible ? root : keepParent, 0);
            moveAction(submit, visible ? root : submitParent, 20);
        }
        if (!visible) pager.scrollTo(0, 0);
        for (var entry : items.entrySet()) {
            View row = entry.getValue();
            var image = visible ? model.sample(entry.getKey()) : null;
            ((ImageView) row.findViewById(R.id.optionalProofPhoto)).setImageBitmap(image);
            row.findViewById(R.id.optionalProofEmpty).setVisibility(image == null ? View.VISIBLE : View.GONE);
            View picker = row.findViewById(R.id.optionalProofSelect);
            picker.setEnabled(!model.busy());
            var title = ((TextView) row.findViewById(R.id.optionalProofLabel)).getText();
            picker.setContentDescription(row.getContext().getString(
                    image == null ? R.string.optional_proof_add : R.string.optional_proof_view, title));
            View clear = row.findViewById(R.id.optionalReviewView);
            clear.setEnabled(!model.busy());
            clear.setVisibility(image == null ? View.GONE : View.VISIBLE);
        }
    }
}
