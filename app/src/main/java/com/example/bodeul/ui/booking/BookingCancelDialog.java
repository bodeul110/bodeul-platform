package com.example.bodeul.ui.booking;

import android.app.Dialog;
import android.content.Context;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import com.example.bodeul.R;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.BookingCancellation;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.ui.common.DetailViews;
import com.example.bodeul.ui.common.DialogContent;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import java.util.function.Consumer;

/** 예약 목록과 상세가 같은 취소 절차를 사용한다. 사유는 마지막 확인창을 벗어나지 않는다. */
final class BookingCancelDialog {
    private static final int LIMIT = 100;
    private Dialog active;
    private BookingCancellation shown;

    void open(Context context, User user, AppointmentRequest request, Consumer<BookingCancellation> confirm) {
        if (active != null) return;
        shown = BookingCancellation.capture(user, request);
        if (shown == null) return;
        if (shown.status() == AppointmentStatus.MATCHED && !BookingStatusCoordinator.isAwaitingDeposit(request)) {
            reasons(context, confirm);
        } else {
            popup(context, null, confirm);
        }
    }

    boolean closeIfChanged(User user, AppointmentRequest request) {
        if (shown == null || shown.matches(user, request)) return false;
        dismiss();
        return true;
    }

    void dismiss() {
        Dialog old = active;
        active = null;
        shown = null;
        if (old != null) old.dismiss();
    }

    private void track(Dialog dialog) {
        active = dialog;
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.setOnDismissListener(unused -> {
            if (active == dialog) {
                active = null;
                shown = null;
            }
        });
    }

    private void popup(Context context, String reason, Consumer<BookingCancellation> confirm) {
        Dialog dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_booking_cancel);
        Window window = dialog.getWindow();
        window.setBackgroundDrawableResource(R.drawable.bg_final_profile_surface);
        track(dialog);
        TextView title = dialog.findViewById(R.id.cancelDialogTitle);
        TextView body = dialog.findViewById(R.id.cancelDialogBody);
        TextView positive = dialog.findViewById(android.R.id.button1);
        TextView keep = dialog.findViewById(android.R.id.button2);
        if (reason == null) {
            title.setText(R.string.booking_cancel_match_title);
            body.setText(R.string.booking_cancel_match_body);
            positive.setText(R.string.booking_cancel_match_title);
        } else {
            title.setText(R.string.booking_cancel_dialog_title);
            body.setText(context.getString(R.string.booking_cancel_review,
                    context.getString(R.string.booking_cancel_dialog_body_matched), reason));
            positive.setText(R.string.booking_cancel_dialog_confirm);
        }
        keep.setOnClickListener(v -> dialog.dismiss());
        positive.setOnClickListener(v -> {
            if (active != dialog || !dialog.isShowing() || shown == null) return;
            BookingCancellation snapshot = shown;
            dismiss();
            confirm.accept(snapshot);
        });
        dialog.show();
        int width = context.getResources().getDisplayMetrics().widthPixels - DetailViews.dp(context, 30);
        window.setLayout(Math.min(width, DetailViews.dp(context, 340)), WindowManager.LayoutParams.WRAP_CONTENT);
    }

    private void reasons(Context context, Consumer<BookingCancellation> confirm) {
        BottomSheetDialog sheet = new BottomSheetDialog(context);
        View root = DialogContent.inflate(LayoutInflater.from(sheet.getContext()), R.layout.sheet_booking_cancel);
        sheet.setContentView(root);
        track(sheet);
        View close = root.findViewById(R.id.closeCancelReasons);
        RadioGroup group = root.findViewById(R.id.cancelReasonGroup);
        EditText note = root.findViewById(R.id.cancelReasonNote);
        View panel = root.findViewById(R.id.cancelReasonNotePanel);
        TextView count = root.findViewById(R.id.cancelReasonCount);
        View review = root.findViewById(R.id.reviewBookingCancel);
        close.setOnClickListener(v -> sheet.dismiss());
        note.setFilters(new InputFilter[]{(src, from, end, dest, left, right) -> {
            int remaining = LIMIT - Character.codePointCount(dest, 0, left) - Character.codePointCount(dest, right, dest.length());
            if (Character.codePointCount(src, from, end) <= remaining) return null;
            return remaining <= 0 ? "" : src.subSequence(from, Character.offsetByCodePoints(src, from, remaining));
        }});
        Runnable refresh = () -> {
            int id = group.getCheckedRadioButtonId();
            int length = Character.codePointCount(note.getText(), 0, note.length());
            count.setText(context.getString(R.string.booking_cancel_reason_count, length, LIMIT));
            review.setEnabled(id != View.NO_ID && (id != R.id.cancelReasonOther || !note.getText().toString().trim().isEmpty()));
        };
        note.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) { refresh.run(); }
        });
        group.setOnCheckedChangeListener((choices, id) -> {
            for (int i = 0; i < group.getChildCount(); i++) {
                RadioButton option = (RadioButton) group.getChildAt(i);
                option.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0,
                        option.getId() == id ? R.drawable.bodeul_final_document_check : 0, 0);
            }
            panel.setVisibility(id == R.id.cancelReasonOther ? View.VISIBLE : View.GONE);
            if (id != R.id.cancelReasonOther) {
                note.clearFocus();
                note.setText("");
                WindowCompat.getInsetsController(sheet.getWindow(), root).hide(WindowInsetsCompat.Type.ime());
            }
            refresh.run();
        });
        review.setOnClickListener(v -> {
            if (active != sheet || !sheet.isShowing() || !review.isEnabled()) return;
            RadioButton selected = group.findViewById(group.getCheckedRadioButtonId());
            if (selected == null) return;
            String text = selected.getId() == R.id.cancelReasonOther
                    ? note.getText().toString().trim() : selected.getText().toString();
            sheet.setOnDismissListener(null);
            sheet.dismiss();
            popup(context, text, confirm);
        });
        sheet.show();
        BookingSelectorSheet.configure(sheet, 620);
    }
}
