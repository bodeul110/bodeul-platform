package com.example.bodeul.ui.booking;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.example.bodeul.R;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.ui.booking.BookingPatientHistory.Entry;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** 입력 폼과 같은 화면 수명만 사용한다. Intent나 저장 상태에는 환자 정보를 전달하지 않는다. */
final class BookingPatientHistoryDialog extends Dialog {
    private final BookingPatientHistory.Source source;
    private final Consumer<Entry> apply;
    private final Predicate<Entry> needsReset;
    private Dialog confirmation;
    private final TextView status;
    private final View retry;
    private final LinearLayout list;
    private int generation;

    BookingPatientHistoryDialog(Context context, BookingPatientHistory.Source source, Consumer<Entry> apply) {
        this(context, source, entry -> false, apply);
    }

    BookingPatientHistoryDialog(Context context, BookingPatientHistory.Source source,
                                Predicate<Entry> needsReset, Consumer<Entry> apply) {
        super(context, R.style.Theme_Bodeul_FinalBooking);
        this.needsReset = needsReset;
        this.source = source;
        this.apply = apply;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        setContentView(R.layout.dialog_booking_patient_history);
        View root = findViewById(R.id.bookingPatientHistoryRoot);
        root.setSaveFromParentEnabled(false);
        BookingSelectorInsets.apply(getWindow(), root);
        status = findViewById(R.id.bookingPatientHistoryStatus);
        list = findViewById(R.id.bookingPatientHistoryList);
        retry = findViewById(R.id.bookingPatientHistoryRetry);
        retry.setOnClickListener(v -> load(null));
        findViewById(R.id.bookingPatientHistoryBack).setOnClickListener(v -> dismiss());
        setOnShowListener(ignored -> load(null));
    }

    private void load(Entry selected) {
        int token = ++generation;
        status.setText(R.string.booking_patient_history_loading);
        status.setVisibility(View.VISIBLE);
        retry.setVisibility(View.GONE);
        list.removeAllViews();
        source.load(selected, () -> token == generation && isShowing(), new RepositoryCallback<>() {
            @Override public void onSuccess(List<Entry> rows) {
                if (token != generation || !isShowing()) return;
                if (selected != null) {
                    apply.accept(rows.get(0));
                    dismiss();
                } else if (rows.isEmpty()) {
                    status.setText(R.string.booking_patient_history_empty);
                } else {
                    status.setVisibility(View.GONE);
                    for (Entry entry : rows) addRow(entry, token);
                }
            }

            @Override public void onError(String ignored) {
                if (token != generation || !isShowing()) return;
                status.setText(R.string.booking_patient_history_failed);
                retry.setVisibility(View.VISIBLE);
            }
        });
    }

    private void addRow(Entry entry, int token) {
        View row = getLayoutInflater().inflate(R.layout.item_booking_patient_history, list, false);
        ((TextView) row.findViewById(R.id.bookingPatientHistoryName)).setText(entry.name());
        TextView summary = row.findViewById(R.id.bookingPatientHistorySummary);
        if (entry.patientCode() == null) {
            summary.setText(getContext().getString(R.string.booking_patient_history_summary,
                    entry.height(), entry.weight(), entry.maskedPhone()));
            boolean female = "FEMALE".equals(entry.sex());
            TextView sex = row.findViewById(R.id.bookingPatientHistorySex);
            sex.setText(female ? R.string.booking_care_female : R.string.booking_care_male);
            sex.setTextColor(getContext().getColor(female ? R.color.booking_patient_female_text
                    : R.color.final_text_accent_accessible));
            sex.setBackgroundTintList(ColorStateList.valueOf(getContext().getColor(female
                    ? R.color.booking_patient_female_bg : R.color.booking_patient_male_bg)));
            ((TextView) row.findViewById(R.id.bookingPatientHistoryAge)).setText(
                    getContext().getString(R.string.booking_patient_history_age, entry.age()));
        } else {
            summary.setText(entry.maskedPhone());
            row.findViewById(R.id.bookingPatientHistoryTags).setVisibility(View.GONE);
        }
        row.setOnClickListener(v -> {
            if (token != generation || !isShowing() || confirmation != null) return;
            if (!needsReset.test(entry)) {
                load(entry);
                return;
            }
            var prompt = new com.google.android.material.dialog.MaterialAlertDialogBuilder(getContext())
                    .setMessage(R.string.booking_patient_history_switch_message)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.booking_patient_history_switch, (d, w) -> {
                        if (token == generation && isShowing()) load(entry);
                    }).create();
            confirmation = prompt;
            prompt.setOnDismissListener(d -> confirmation = null);
            prompt.show();
        });
        list.addView(row);
    }

    @Override public void dismiss() {
        generation++;
        if (confirmation != null) confirmation.dismiss();
        list.removeAllViews();
        super.dismiss();
    }
}
