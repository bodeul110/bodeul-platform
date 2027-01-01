package com.example.bodeul.ui.profile;

import android.content.Context;
import android.content.Intent;
import android.view.Gravity;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import com.example.bodeul.R;
import com.example.bodeul.data.PreviewCardWallet;
import com.example.bodeul.data.PreviewCardWallet.Card;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.ui.common.DetailViews;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public class PreviewCardActivity extends SettingsDetailActivity {
    private static final String EDIT = "editPreviewCard";
    private Card selected;

    static Intent intent(Context context, @Nullable Card edit) {
        Intent intent = new Intent(context, PreviewCardActivity.class);
        if (edit != null) intent.putExtra(EDIT, edit.id());
        return intent;
    }

    @Override protected int titleResource() {
        return getIntent().hasExtra(EDIT) ? R.string.preview_card_edit : R.string.preview_card_register;
    }

    @Override protected void onPrivateStateCleared() { selected = null; }

    @Override protected void showUser(User current, int attempt) {
        PreviewCardWallet wallet = PreviewCardWallet.open(this, current);
        if (wallet == null) { finish(); return; }
        Card original = wallet.find(getIntent().getStringExtra(EDIT));
        if (original == null && getIntent().hasExtra(EDIT)) { stale(); return; }
        selected = original;
        ready();
        DetailViews.space(content, 22);
        TextView issuer = field(R.string.preview_card_select);
        issuer.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, android.R.drawable.arrow_down_float, 0);
        issuer.setFocusable(true);
        DetailViews.space(content, 20);
        TextView digits = field(R.string.preview_card_number);
        DetailViews.space(content, 10);
        DetailViews.muted(DetailViews.text(content, getString(R.string.preview_card_help), R.style.FinalSettingsValue));
        content.addView(new android.view.View(this), new LinearLayout.LayoutParams(-1, 0, 1));
        CheckBox primary = new androidx.appcompat.widget.AppCompatCheckBox(this);
        primary.setText(R.string.preview_card_default_set);
        primary.setMinHeight(DetailViews.dp(this, 48));
        primary.setChecked(wallet.cards().isEmpty() || (original != null && original.equals(wallet.cards().get(0))));
        primary.setEnabled(!primary.isChecked());
        content.addView(primary, -1, -2);
        DetailViews.space(content, 10);
        Button save = DetailViews.action(content, original == null ? R.string.preview_card_save
                : R.string.preview_card_save_changes, () -> {
            if (!isCurrent(attempt) || selected == null) return;
            if (wallet.save(original, selected, primary.isChecked())) finish();
            else stale();
        });
        save.getLayoutParams().width = -1;
        String[] labels = getResources().getStringArray(R.array.preview_card_issuers);
        Runnable render = () -> {
            issuer.setText(selected == null ? getString(R.string.preview_card_unselected) : labels[selected.issuer()]);
            digits.setText(selected == null ? getString(R.string.preview_card_generated)
                    : getString(R.string.preview_card_mask, selected.digits()));
            save.setEnabled(selected != null);
        };
        render.run();
        issuer.setOnClickListener(v -> choose(labels, index -> {
            if (original != null && original.issuer() == index) selected = original;
            else if (selected == null || selected.issuer() != index) selected = wallet.issue(index);
            render.run();
        }));
    }

    private void stale() {
        Toast.makeText(this, R.string.preview_card_stale, Toast.LENGTH_SHORT).show();
        finish();
    }

    private TextView field(int name) {
        DetailViews.text(content, getString(name), R.style.FinalProfileBody);
        DetailViews.space(content, 8);
        TextView value = DetailViews.text(content, "", R.style.FinalSettingsValue);
        int pad = DetailViews.dp(this, 14);
        value.setPadding(pad, pad, pad, pad);
        value.setMinHeight(DetailViews.dp(this, 52));
        value.setGravity(Gravity.CENTER_VERTICAL);
        value.setBackgroundResource(R.drawable.bg_final_guide_input);
        return value;
    }

    private void choose(String[] labels, java.util.function.IntConsumer onSelect) {
        ScrollView body = new ScrollView(this);
        GridLayout grid = new GridLayout(this);
        int columns = getResources().getConfiguration().fontScale > 1.3f ? 1 : 2;
        grid.setColumnCount(columns);
        body.addView(grid, -1, -2);
        int gap = DetailViews.dp(this, 5);
        grid.setPadding(gap * 2, gap * 2, gap * 2, gap * 2);
        for (int i = 0; i < labels.length; i++) {
            int index = i;
            TextView choice = new androidx.appcompat.widget.AppCompatTextView(this);
            choice.setTextAppearance(this, R.style.FinalSettingsValue);
            choice.setText(labels[index]);
            choice.setMinHeight(DetailViews.dp(this, 54));
            choice.setGravity(Gravity.CENTER);
            choice.setFocusable(true);
            choice.setBackgroundResource(R.drawable.bg_final_guide_input);
            GridLayout.LayoutParams size = new GridLayout.LayoutParams();
            size.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            size.width = 0;
            size.setMargins(gap, gap, gap, gap);
            grid.addView(choice, size);
            choice.setOnClickListener(v -> {
                dismissDialog();
                onSelect.accept(index);
            });
        }
        dialog = new MaterialAlertDialogBuilder(this).setTitle(R.string.preview_card_select)
                .setView(body).setNegativeButton(android.R.string.cancel, null).show();
    }
}
