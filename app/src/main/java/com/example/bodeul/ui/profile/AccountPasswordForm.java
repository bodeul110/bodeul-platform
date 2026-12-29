package com.example.bodeul.ui.profile;

import android.graphics.Rect;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.example.bodeul.R;
import com.example.bodeul.domain.model.PasswordChangePolicy;
import com.example.bodeul.domain.model.PasswordChangePolicy.Result;

final class AccountPasswordForm {
    interface Submit { void change(String current, String next); }

    private final EditText current;
    private final EditText next;
    private final EditText repeat;
    private final TextView error;
    private final Button submit;
    private final TextWatcher watcher;

    AccountPasswordForm(LinearLayout content, Runnable clearError, Submit action) {
        View root = LayoutInflater.from(content.getContext()).inflate(R.layout.include_account_password, content, false);
        content.addView(root);
        current = root.findViewById(R.id.accountPasswordCurrent);
        next = root.findViewById(R.id.accountPasswordNext);
        repeat = root.findViewById(R.id.accountPasswordRepeat);
        error = root.findViewById(R.id.accountPasswordError);
        submit = root.findViewById(R.id.buttonAccountChange);
        fitHint(current, R.string.account_password_previous_compact);
        fitHint(next, R.string.account_password_new_compact);
        fitHint(repeat, R.string.account_password_repeat_compact);
        watcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) {
                if (!current.isEnabled()) return;
                clearError.run();
                validate(null);
            }
        };
        current.addTextChangedListener(watcher);
        next.addTextChangedListener(watcher);
        repeat.addTextChangedListener(watcher);
        submit.setOnClickListener(view -> {
            if (!submit.isEnabled()) return;
            clearError.run();
            action.change(current.getText().toString(), next.getText().toString());
        });
        repeat.setOnEditorActionListener((view, id, event) -> {
            if (id != EditorInfo.IME_ACTION_DONE || !submit.isEnabled()) return false;
            return submit.performClick();
        });
    }

    // 한 줄짜리 보안 입력란은 큰 글꼴에서 안내가 잘릴 때만 짧은 문구를 쓴다.
    private static void fitHint(EditText field, int compact) {
        String full = field.getHint().toString();
        field.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            int width = r - l - field.getCompoundPaddingLeft() - field.getCompoundPaddingRight();
            String hint = field.getPaint().measureText(full) > width ? field.getContext().getString(compact) : full;
            if (!hint.contentEquals(field.getHint())) field.setHint(hint);
        });
    }

    void render(boolean sending, String message) {
        current.setEnabled(!sending);
        next.setEnabled(!sending);
        repeat.setEnabled(!sending);
        submit.setText(sending ? R.string.account_password_sending : R.string.account_password_submit);
        validate(message);
    }

    private void validate(String message) {
        Result result = PasswordChangePolicy.validate(current.getText().toString(), next.getText().toString(),
                repeat.getText().toString());
        submit.setVisibility(!current.isEnabled() || current.length() + next.length() + repeat.length() > 0
                ? View.VISIBLE : View.GONE);
        submit.setEnabled(current.isEnabled() && result == Result.VALID);
        repeat.setTextColor(repeat.getContext().getColor(result == Result.MISMATCH
                ? R.color.final_text_error : R.color.final_text_primary));
        if (message != null) {
            error.setText(message);
        } else {
            switch (result) {
                case TOO_SHORT: error.setText(R.string.account_password_short); break;
                case EDGE_SPACE: error.setText(R.string.account_password_space); break;
                case SAME: error.setText(R.string.account_password_same); break;
                case MISMATCH: error.setText(R.string.account_password_mismatch); break;
                default: error.setText(null);
            }
        }
        error.setVisibility(error.length() == 0 ? View.GONE : View.VISIBLE);
        revealFeedback();
    }

    void revealFeedback() {
        View target = error.getVisibility() == View.VISIBLE ? error : submit;
        if (target == submit && (!submit.isEnabled() || !repeat.hasFocus())) return;
        target.post(() -> {
            if (!target.isShown()) return;
            Rect bounds = new Rect();
            target.getDrawingRect(bounds);
            target.requestRectangleOnScreen(bounds, true);
        });
    }

    void clear() {
        for (EditText field : new EditText[] { current, next, repeat }) {
            field.removeTextChangedListener(watcher);
            field.getText().clear();
        }
        repeat.setOnEditorActionListener(null);
        submit.setOnClickListener(null);
    }
}
