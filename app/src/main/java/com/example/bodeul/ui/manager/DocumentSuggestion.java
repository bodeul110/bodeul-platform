package com.example.bodeul.ui.manager;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.example.bodeul.R;
import com.example.bodeul.ui.common.DetailViews;
import com.google.android.gms.tasks.Task;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** 인식기 준비를 기다리는 동안에도 직접 입력할 수 있다. 한번 편집한 칸은 지워도 자동으로 채우지 않는다. */
final class DocumentSuggestion<T> implements TextWatcher {
    private final TextView status;
    private final int manual;
    private final BooleanSupplier active;
    private final Supplier<Task<T>> read;
    private final Consumer<T> suggest;
    private final EditText[] fields;
    private final Button retry;
    private boolean edited;

    DocumentSuggestion(TextView status, int manual, BooleanSupplier active, Supplier<Task<T>> read,
                       Consumer<T> suggest, EditText... fields) {
        this.status = status;
        this.manual = manual;
        this.active = active;
        this.read = read;
        this.suggest = suggest;
        this.fields = fields;
        LinearLayout body = (LinearLayout) status.getParent();
        retry = DetailViews.action(body, R.string.guide_reader_retry, () -> {
            if (!edited && active.getAsBoolean()) {
                KoreanDocumentReader.prepare(status.getContext());
                start();
            }
        });
        body.removeView(retry);
        body.addView(retry, body.indexOfChild(status) + 1);
        for (EditText field : fields) field.addTextChangedListener(this);
        start();
    }

    private void start() {
        retry.setVisibility(View.GONE);
        status.setText(R.string.guide_photo_reading);
        read.get().addOnCompleteListener(task -> {
            if (edited || !active.getAsBoolean()) return;
            if (!task.isSuccessful()) {
                status.setText(KoreanDocumentReader.isPreparing(task.getException())
                        ? R.string.guide_reader_preparing : R.string.guide_reader_unavailable);
                retry.setVisibility(View.VISIBLE);
                return;
            }
            detach();
            suggest.accept(task.getResult());
        });
    }

    private void detach() {
        for (EditText field : fields) field.removeTextChangedListener(this);
        retry.setOnClickListener(null);
        retry.setVisibility(View.GONE);
    }

    @Override public void afterTextChanged(Editable value) {
        edited = true;
        detach();
        status.setText(manual);
    }

    @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
    @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
}
