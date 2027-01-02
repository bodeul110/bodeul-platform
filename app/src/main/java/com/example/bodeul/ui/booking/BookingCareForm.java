package com.example.bodeul.ui.booking;

import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.example.bodeul.R;
import com.example.bodeul.data.AuthRepository;
import com.example.bodeul.data.BookingRepository;
import com.example.bodeul.domain.model.BookingCareDetails;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.common.DialogContent;
import com.example.bodeul.ui.support.ClientSupportActivity;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** 검수용 추가 정보는 일반 연락처·특이사항이나 화면 복원 번들에 합치지 않는다. */
final class BookingCareForm {
    public static final class Pending extends ViewModel {
        private String owner;
        private String sex, age, height, weight, emergency;
        private List<String> questions;

        void clear() {
            owner = sex = age = height = weight = emergency = null;
            questions = null;
        }
    }

    private final AppCompatActivity activity;
    private final boolean delegated;
    private final Pending pending;
    private final View[] panels;
    private final EditText age, height, weight, emergency;
    private final LinearLayout questions;
    private final View add;
    private final BookingOptionGroupBinder<String> sex, guardianship;
    private String owner;
    private boolean loading;
    private BottomSheetDialog notice;
    private BookingPatientHistoryDialog history;

    BookingCareForm(BookingActivity activity, AuthRepository auth, BookingRepository repository) {
        this(activity, false);
        bindHistory(auth, repository);
    }

    BookingCareForm(GuardianBookingInboxActivity activity) {
        this(activity, true);
        activity.findViewById(R.id.carePatientHistory).setVisibility(View.GONE);
    }

    private BookingCareForm(AppCompatActivity activity, boolean delegated) {
        this.activity = activity;
        this.delegated = delegated;
        pending = delegated ? new Pending() : new ViewModelProvider(activity).get(Pending.class);
        panels = new View[]{activity.findViewById(R.id.carePatient), activity.findViewById(R.id.careGuardianship),
                activity.findViewById(R.id.careHealth)};
        for (View panel : panels) panel.setSaveFromParentEnabled(false);
        sex = choice(R.id.careFemale, "FEMALE", R.id.careMale, "MALE", R.id.careSexError);
        guardianship = choice(R.id.careYes, "YES", R.id.careNo, "NO", R.id.careGuardianshipError);
        age = activity.findViewById(R.id.careAge);
        height = activity.findViewById(R.id.careHeight);
        weight = activity.findViewById(R.id.careWeight);
        emergency = activity.findViewById(R.id.careEmergency);
        questions = activity.findViewById(R.id.careQuestions);
        add = activity.findViewById(R.id.careAddQuestion);
        add.setOnClickListener(v -> append("", true));
        activity.findViewById(R.id.careGuardianshipInfo).setOnClickListener(v -> showNotice());
    }

    private void bindHistory(AuthRepository auth, BookingRepository repository) {
        activity.findViewById(R.id.carePatientHistory).setOnClickListener(v -> {
            if (!active() || loading || history != null) return;
            String expected = owner;
            var dialog = new BookingPatientHistoryDialog(activity, BookingPatientHistory.self(auth, repository, expected),
                    entry -> {
                        if (loading || !expected.equals(owner)) return;
                        sex.setSelection(entry.sex());
                        age.setText(String.format(java.util.Locale.ROOT, "%d", entry.age()));
                        height.setText(String.format(java.util.Locale.ROOT, "%d", entry.height()));
                        weight.setText(String.format(java.util.Locale.ROOT, "%d", entry.weight()));
                        for (int id : new int[]{R.id.careSexError, R.id.careAgeError, R.id.careHeightError, R.id.careWeightError}) {
                            activity.findViewById(id).setVisibility(View.GONE);
                        }
                    });
            history = dialog;
            dialog.setOnDismissListener(ignored -> history = null);
            dialog.show();
        });
    }

    private BookingOptionGroupBinder<String> choice(int first, String left, int second, String right, int error) {
        LinkedHashMap<String, MaterialButton> options = new LinkedHashMap<>();
        options.put(left, activity.findViewById(first));
        options.put(right, activity.findViewById(second));
        BookingOptionGroupBinder<String> group = new BookingOptionGroupBinder<>(activity, options, "");
        group.useFinalBookingStyle();
        group.setSelectionChangedListener(() -> {
            options.forEach((value, button) -> button.setIconResource(
                    value.equals(group.getSelection()) ? R.drawable.bodeul_final_booking_check : 0));
            activity.findViewById(error).setVisibility(View.GONE);
            if ("YES".equals(group.getSelection())) showNotice();
        });
        return group;
    }

    boolean active() { return owner != null; }

    void bind(@Nullable User patient, boolean resume) {
        String next = patient != null && patient.getRole() == UserRole.PATIENT ? patient.getId() : null;
        reset(next, resume);
    }

    void resetDelegated(boolean active) {
        if (!delegated) throw new IllegalStateException();
        if (notice != null) notice.dismiss();
        reset(active ? "guardian" : null, false);
    }

    boolean hasInput() {
        return !sex.getSelection().isEmpty() || !guardianship.getSelection().isEmpty()
                || !text(age).isEmpty() || !text(height).isEmpty() || !text(weight).isEmpty()
                || !text(emergency).isEmpty() || questions.getChildCount() > 0;
    }

    private void reset(@Nullable String next, boolean resume) {
        if (resume && next != null && next.equals(owner)) return;
        if (history != null) history.dismiss();
        owner = next;
        for (View panel : panels) panel.setVisibility(active() ? View.VISIBLE : View.GONE);
        boolean restore = resume && active() && owner.equals(pending.owner);
        sex.setSelection(restore ? pending.sex : "");
        // 후견 응답은 현재 화면에서만 확인한다. 재생성 시 새로 선택해야 한다.
        guardianship.setSelection("");
        age.setText(restore ? pending.age : null);
        height.setText(restore ? pending.height : null);
        weight.setText(restore ? pending.weight : null);
        emergency.setText(restore ? pending.emergency : null);
        questions.removeAllViews();
        if (restore) for (String question : pending.questions) append(question, false);
        pending.clear();
        updateRows();
        clearErrors();
    }

    void onStop() {
        if (history != null) history.dismiss();
        if (notice != null) notice.dismiss();
        if (!active()) return;
        pending.owner = owner;
        pending.sex = sex.getSelection();
        pending.age = text(age);
        pending.height = text(height);
        pending.weight = text(weight);
        pending.emergency = text(emergency);
        pending.questions = questionValues();
    }

    void setLoading(boolean loading) {
        this.loading = loading;
        if (loading && history != null) history.dismiss();
        for (View panel : panels) enabled(panel, !loading);
        updateRows();
    }

    private static void enabled(View view, boolean enabled) {
        view.setEnabled(enabled);
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) enabled(group.getChildAt(i), enabled);
        }
    }

    private void append(String value, boolean focus) {
        if (!active() || questions.getChildCount() >= BookingCareDetails.MAX_QUESTIONS || (focus && loading)) return;
        View row = activity.getLayoutInflater().inflate(R.layout.item_booking_care_question, questions, false);
        EditText input = row.findViewById(R.id.careQuestionText);
        input.setText(value);
        row.findViewById(R.id.careQuestionRemove).setOnClickListener(v -> {
            if (loading) return;
            questions.removeView(row);
            updateRows();
            activity.findViewById(R.id.careQuestionError).setVisibility(View.GONE);
        });
        questions.addView(row);
        updateRows();
        if (focus) {
            input.requestFocus();
            input.post(() -> {
                if (input.hasFocus() && input.isShown()) WindowCompat.getInsetsController(activity.getWindow(), input)
                        .show(WindowInsetsCompat.Type.ime());
            });
        }
    }

    private void updateRows() {
        for (int i = 0; i < questions.getChildCount(); i++) {
            View row = questions.getChildAt(i);
            ((TextView) row.findViewById(R.id.careQuestionNumber)).setText(
                    activity.getString(R.string.booking_care_number, i + 1));
            ((EditText) row.findViewById(R.id.careQuestionText)).setHint(
                    activity.getString(R.string.booking_care_hint, i + 1));
            row.findViewById(R.id.careQuestionRemove).setContentDescription(
                    activity.getString(R.string.booking_care_remove, i + 1));
        }
        boolean available = questions.getChildCount() < BookingCareDetails.MAX_QUESTIONS;
        add.setEnabled(!loading && available);
        add.setAlpha(available ? 1f : 0.5f);
    }

    private static String text(EditText input) { return input.getText().toString(); }

    private List<String> questionValues() {
        List<String> entries = new ArrayList<>();
        for (int i = 0; i < questions.getChildCount(); i++) {
            entries.add(text(questions.getChildAt(i).findViewById(R.id.careQuestionText)));
        }
        return entries;
    }

    private static int number(EditText input) {
        String value = text(input);
        return value.matches("[0-9]{1,3}") ? Integer.parseInt(value) : 0;
    }

    private String phone() { return text(emergency).replace("-", "").replace(" ", ""); }

    private boolean showError(int id, boolean valid) {
        activity.findViewById(id).setVisibility(valid ? View.GONE : View.VISIBLE);
        return valid;
    }

    void clearErrors() {
        for (int id : new int[]{R.id.careSexError, R.id.careAgeError, R.id.careHeightError, R.id.careWeightError,
                R.id.careGuardianshipError, R.id.careQuestionError, R.id.careEmergencyError}) {
            activity.findViewById(id).setVisibility(View.GONE);
        }
    }

    boolean validate(BookingStep step, boolean matching) {
        if (!active()) return true;
        if (step == BookingStep.VISIT) {
            TextView error = activity.findViewById(R.id.careGuardianshipError);
            error.setText("YES".equals(guardianship.getSelection()) ? R.string.booking_care_unavailable
                    : R.string.booking_care_missing_guardianship);
            return showError(error.getId(), "NO".equals(guardianship.getSelection()));
        }
        if (!matching) return true;
        if (step == BookingStep.PARTICIPANT) {
            boolean valid = showError(R.id.careSexError, !sex.getSelection().isEmpty());
            if (delegated) ((TextView) activity.findViewById(R.id.careAgeError)).setText(R.string.guardian_preview_age);
            valid &= showError(R.id.careAgeError, number(age) >= (delegated ? 19 : 1) && number(age) <= 120);
            valid &= showError(R.id.careHeightError, number(height) >= 30 && number(height) <= 250);
            valid &= showError(R.id.careWeightError, number(weight) >= 1 && number(weight) <= 350);
            return valid;
        }
        if (step == BookingStep.HEALTH) {
            boolean valid = true;
            for (String entry : questionValues()) {
                String value = entry.trim();
                valid &= !value.isEmpty() && value.length() <= BookingCareDetails.MAX_QUESTION_LENGTH && value.indexOf(0) < 0;
            }
            return showError(R.id.careQuestionError, valid)
                    & showError(R.id.careEmergencyError, phone().matches("0[0-9]{8,10}"));
        }
        return true;
    }

    BookingCareDetails details() {
        return new BookingCareDetails(sex.getSelection(), number(age), number(height), number(weight),
                questionValues(), phone());
    }

    private void showNotice() {
        if (!active() || loading || notice != null) return;
        BottomSheetDialog sheet = new BottomSheetDialog(activity);
        View root = DialogContent.inflate(activity.getLayoutInflater(), R.layout.sheet_booking_guardianship);
        sheet.setContentView(root);
        if (sheet.getWindow() != null) sheet.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        root.findViewById(R.id.careClose).setOnClickListener(v -> sheet.dismiss());
        root.findViewById(R.id.careConfirm).setOnClickListener(v -> sheet.dismiss());
        root.findViewById(R.id.careInquire).setOnClickListener(v -> {
            sheet.dismiss();
            activity.startActivity(ClientSupportActivity.createIntent(activity));
        });
        sheet.setOnDismissListener(unused -> notice = null);
        notice = sheet;
        sheet.show();
        BookingSelectorSheet.expand(sheet);
    }
}
