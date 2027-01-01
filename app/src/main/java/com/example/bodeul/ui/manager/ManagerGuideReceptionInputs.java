package com.example.bodeul.ui.manager;

import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.example.bodeul.R;

/** 접수 번호 입력과 분 단위 입력의 적용 동작은 전송과 분리한다. */
final class ManagerGuideReceptionInputs {
    private final EditText queue;
    private final EditText wait;
    private final View applyQueue;
    private final View applyWait;
    private final View waitUnit;
    private final View editWait;
    private final View waitError;
    private final TextView helper;
    private final View share;
    private boolean writable;

    ManagerGuideReceptionInputs(View root) {
        queue = root.findViewById(R.id.inputGuideReceptionQueue);
        wait = root.findViewById(R.id.inputGuideReceptionWaitMinutes);
        applyQueue = root.findViewById(R.id.buttonGuideReceptionApplyQueue);
        applyWait = root.findViewById(R.id.buttonGuideReceptionApplyWait);
        waitUnit = root.findViewById(R.id.textGuideReceptionUnit);
        editWait = root.findViewById(R.id.imageGuideReceptionEditWait);
        waitError = root.findViewById(R.id.textGuideReceptionError);
        helper = root.findViewById(R.id.textGuideReceptionHelper);
        share = root.findViewById(R.id.buttonGuideReceptionShare);
        LinearLayout fields = root.findViewById(R.id.guideReceptionFields);
        var config = root.getResources().getConfiguration();
        if (config.screenWidthDp < 350 || config.fontScale > 1.15f) {
            fields.setOrientation(LinearLayout.VERTICAL);
            for (int i = 0; i < fields.getChildCount(); i++) {
                View panel = fields.getChildAt(i);
                var params = (LinearLayout.LayoutParams) panel.getLayoutParams();
                params.width = LinearLayout.LayoutParams.MATCH_PARENT;
                params.weight = 0;
                params.topMargin = params.getMarginStart();
                params.setMarginStart(0);
                panel.setLayoutParams(params);
            }
        }
        bindField(queue, root.findViewById(R.id.guideReceptionQueuePanel), applyQueue);
        bindField(wait, root.findViewById(R.id.guideReceptionWaitPanel), applyWait);
    }

    private void bindField(EditText field, View panel, View apply) {
        panel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        panel.setOnClickListener(v -> focus(field));
        apply.setOnClickListener(v -> apply(field));
        field.setOnFocusChangeListener((v, focused) -> render());
        field.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_NEXT && action != EditorInfo.IME_ACTION_DONE) return false;
            apply(field);
            return true;
        });
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { render(); }
        });
    }

    private void focus(EditText input) {
        if (!writable || !input.requestFocus()) return;
        input.setSelection(input.length());
        InputMethodManager ime = (InputMethodManager) input.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (ime != null) ime.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
    }

    private void apply(EditText input) {
        if (!writable) return;
        if (!validQueue()) {
            focus(queue);
            queue.setError(queue.getContext().getString(R.string.guide_reception_queue_required));
        } else if (minutes() == 0) {
            focus(wait);
            if (input == wait) wait.setError(wait.getContext().getString(R.string.guide_reception_wait_required));
        } else {
            finishInput();
        }
    }

    void finishInput() {
        EditText selected = queue.hasFocus() ? queue : wait;
        InputMethodManager ime = (InputMethodManager) selected.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (ime != null) ime.hideSoftInputFromWindow(selected.getWindowToken(), 0);
        selected.clearFocus();
    }

    void clear() {
        queue.setText(null);
        wait.setText(null);
        queue.setError(null);
        wait.setError(null);
        queue.clearFocus();
        wait.clearFocus();
    }

    void setWritable(boolean enabled) {
        writable = enabled;
        queue.setEnabled(enabled);
        wait.setEnabled(enabled);
        render();
    }

    void applyScan(ReceptionTicket ticket) {
        if (!writable) return;
        clear();
        queue.setText(ticket.queue());
        wait.setText(ticket.minutes());
        if (ticket.minutes().isEmpty()) focus(wait);
    }

    private boolean validQueue() {
        return ManagerGuideReceptionInputPolicy.isValidQueue(queue.getText().toString());
    }

    private int minutes() {
        return ManagerGuideReceptionInputPolicy.parseWaitMinutes(wait.getText().toString());
    }

    private void render() {
        boolean hasQueue = validQueue();
        boolean hasMinutes = minutes() > 0;
        boolean valid = hasQueue && hasMinutes;
        share.setEnabled(writable && valid);
        helper.setText(valid ? R.string.guide_reception_review : R.string.guide_reception_hero_body);
        applyQueue.setVisibility(writable && hasQueue && queue.hasFocus() ? View.VISIBLE : View.GONE);
        applyWait.setVisibility(writable && hasMinutes && wait.hasFocus() ? View.VISIBLE : View.GONE);
        queue.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0,
                writable && hasQueue && !queue.hasFocus() ? R.drawable.bodeul_guide_reception_edit : 0, 0);
        waitUnit.setVisibility(hasMinutes && !wait.hasFocus() ? View.VISIBLE : View.GONE);
        editWait.setVisibility(writable && hasMinutes && !wait.hasFocus() ? View.VISIBLE : View.GONE);
        waitError.setVisibility(wait.length() > 0 && !hasMinutes ? View.VISIBLE : View.GONE);
    }

    String message() {
        if (!writable || !validQueue() || minutes() == 0) return null;
        return share.getContext().getString(R.string.guide_reception_share_format,
                queue.getText().toString().trim(), minutes());
    }
}
