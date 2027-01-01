package com.example.bodeul.ui.manager;

import android.content.Context;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.example.bodeul.R;

import java.util.List;

/** 기존 진료 메모 초안을 단일 원본으로 사용해 다시 들어와도 번호별 답변을 복원한다. */
final class ManagerGuideAnswers {
    private final View root;
    private final LinearLayout rows;
    private final EditText note;
    private boolean syncing;

    ManagerGuideAnswers(View root) {
        this.root = root;
        rows = root.findViewById(R.id.guideConsultationAnswerRows);
        note = root.findViewById(R.id.inputGuideConsultationFieldNote);
        note.addTextChangedListener(new Change() {
            @Override public void afterTextChanged(Editable text) { restore(); }
        });
    }

    static void showQuestionList(View root) {
        LinearLayout rows = root.findViewById(R.id.guideConsultationAnswerRows);
        boolean manual = root.findViewById(R.id.guideManualFields).getVisibility() == View.VISIBLE;
        root.findViewById(R.id.guideConsultationQuestions).findViewById(R.id.guideQuestionList)
                .setVisibility(manual && rows.getChildCount() > 0 ? View.GONE : View.VISIBLE);
    }

    static void setEnabled(LinearLayout rows, boolean enabled) {
        for (int i = 0; i < rows.getChildCount(); i++) {
            View row = rows.getChildAt(i);
            row.findViewById(R.id.guideQuestionAnswer).setEnabled(enabled);
            row.findViewById(R.id.guideQuestionApply).setEnabled(enabled);
        }
    }

    void clear() {
        rows.removeAllViews();
        root.findViewById(R.id.guideAnswerHelp).setVisibility(View.GONE);
        showQuestionList(root);
    }

    void bind(List<String> questions) {
        for (int i = 0; i < questions.size(); i++) {
            View row = LayoutInflater.from(rows.getContext())
                    .inflate(R.layout.item_guide_question_answer, rows, false);
            rows.addView(row);
            ((TextView) row.findViewById(R.id.guideQuestionNumber))
                    .setText(rows.getContext().getString(R.string.guide_question_number, i + 1));
            ((TextView) row.findViewById(R.id.guideQuestionText)).setText(questions.get(i));
            bindEditor(row, i + 1);
        }
        root.findViewById(R.id.guideAnswerHelp).setVisibility(View.VISIBLE);
        setEnabled(rows, note.isEnabled());
        restore();
        showQuestionList(root);
    }

    private ConsultationAnswerNote entry(int number) {
        String label = rows.getContext().getString(R.string.guide_question_entry, Integer.toString(number));
        return new ConsultationAnswerNote(note.getText().toString(), label);
    }

    private void restore() {
        if (syncing) return;
        syncing = true;
        try {
            for (int i = 0; i < rows.getChildCount(); i++) {
                EditText input = rows.getChildAt(i).findViewById(R.id.guideQuestionAnswer);
                var entry = entry(i + 1);
                String answer = entry.answer();
                if (!answer.contentEquals(input.getText())) input.setText(answer);
                input.setError(entry.ambiguous() ? input.getContext().getString(R.string.guide_answer_duplicate) : null);
            }
        } finally {
            syncing = false;
        }
    }

    private void bindEditor(View row, int number) {
        EditText input = row.findViewById(R.id.guideQuestionAnswer);
        View apply = row.findViewById(R.id.guideQuestionApply);
        Context context = row.getContext();
        input.setContentDescription(context.getString(R.string.guide_answer_hint_index, number));
        input.setOnFocusChangeListener((v, focused) -> apply.setVisibility(focused ? View.VISIBLE : View.GONE));
        apply.setOnClickListener(v -> {
            InputMethodManager ime = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (ime != null) ime.hideSoftInputFromWindow(input.getWindowToken(), 0);
            input.clearFocus();
            restore();
        });
        input.setFilters(new InputFilter[]{(source, start, end, dest, from, to) -> {
            if (syncing) return null;
            String inserted = source.subSequence(start, end).toString();
            String single = inserted.replace('\r', ' ').replace('\n', ' ');
            String next = dest.subSequence(0, from) + single + dest.subSequence(to, dest.length());
            String merged = entry(number).withAnswer(next);
            if (merged == null || merged.length() > ConsultationAnswerNote.LIMIT || next.length() > ConsultationAnswerNote.LIMIT) {
                input.setError(context.getString(merged == null ? R.string.guide_answer_duplicate : R.string.guide_answer_limit));
                return dest.subSequence(from, to);
            }
            return inserted.equals(single) ? null : single;
        }});
        input.addTextChangedListener(new Change() {
            @Override public void afterTextChanged(Editable text) {
                if (syncing || row.getParent() != rows || !note.isEnabled()) return;
                String next = entry(number).withAnswer(text.toString());
                if (next == null || next.contentEquals(note.getText())) return;
                syncing = true;
                try {
                    // 기존 메모의 미저장 경고·화면 회전·저장 계약을 그대로 거친다.
                    note.setText(next);
                } finally {
                    syncing = false;
                }
            }
        });
    }

    private abstract static class Change implements TextWatcher {
        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
        @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
    }
}
