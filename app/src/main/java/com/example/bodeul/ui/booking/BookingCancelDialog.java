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
import com.example.bodeul.domain.model.AppointmentCancellation;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.BookingCancellation;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.common.DetailViews;
import com.example.bodeul.ui.common.DialogContent;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** 환자의 예약 취소와 매니저의 배정 반납은 사유 입력만 공유한다. */
public final class BookingCancelDialog {
    private static final int LIMIT = 100;
    private Dialog active;
    private BookingCancellation shown;
    private int simulatedRefund;

    void open(Context context, User user, AppointmentRequest request, Consumer<BookingCancellation> confirm) {
        if (active != null) return;
        shown = BookingCancellation.capture(user, request);
        if (shown == null) return;
        BookingCancellation snapshot = shown;
        simulatedRefund = com.example.bodeul.BuildConfig.INTEGRATED_PREVIEW
                ? com.example.bodeul.domain.model.BookingPaymentStatus.fromValue(shown.payment())
                .simulatedRefund(true, request.getFinalPrice()) : 0;
        reasons(context, false, (code, note) -> confirm.accept(snapshot.withReason(code, note)));
    }

    public void showManager(Context context, BiConsumer<String, String> confirm) {
        if (active == null) reasons(context, true, confirm);
    }

    public static String reasonLabel(Context context, AppointmentCancellation cancellation) {
        boolean manager = cancellation.actorRole() == UserRole.MANAGER;
        return switch (cancellation.reasonCode()) {
            case "PERSONAL" -> context.getString(manager
                    ? R.string.booking_cancel_manager_plan : R.string.booking_cancel_reason_plan);
            case "HEALTH" -> context.getString(manager
                    ? R.string.booking_cancel_manager_health : R.string.booking_cancel_reason_health);
            case "TRANSPORT" -> context.getString(R.string.booking_cancel_reason_transit);
            default -> context.getString(R.string.booking_cancel_reason_other);
        };
    }

    boolean closeIfChanged(User user, AppointmentRequest request) {
        if (shown == null || shown.matches(user, request)) return false;
        dismiss();
        return true;
    }

    public void dismiss() {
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

    private void popup(Context context, boolean manager, String reason, Runnable confirm) {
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
        boolean requesting = !manager && shown.status() == AppointmentStatus.REQUESTED;
        title.setText(manager ? R.string.booking_cancel_reason_title
                : requesting ? R.string.booking_cancel_match_title : R.string.booking_cancel_dialog_title);
        int message = manager ? R.string.booking_cancel_manager_body
                : requesting ? R.string.booking_cancel_match_body : R.string.booking_cancel_dialog_body_matched;
        body.setText(context.getString(R.string.booking_cancel_review, context.getString(message), reason));
        if (!manager && simulatedRefund > 0) {
            body.append("\n\n");
            body.append(context.getString(R.string.preview_refund_confirm,
                    new BookingPresentationFormatter(context).formatPrice(simulatedRefund)));
        }
        positive.setText(manager ? R.string.booking_cancel_manager_confirm
                : requesting ? R.string.booking_cancel_match_title : R.string.booking_cancel_dialog_confirm);
        keep.setOnClickListener(v -> dialog.dismiss());
        positive.setOnClickListener(v -> {
            if (active != dialog || !dialog.isShowing()) return;
            dismiss();
            confirm.run();
        });
        dialog.show();
        int width = context.getResources().getDisplayMetrics().widthPixels - DetailViews.dp(context, 30);
        window.setLayout(Math.min(width, DetailViews.dp(context, 340)), WindowManager.LayoutParams.WRAP_CONTENT);
    }

    private void reasons(Context context, boolean manager, BiConsumer<String, String> confirm) {
        BottomSheetDialog sheet = new BottomSheetDialog(context);
        View root = DialogContent.inflate(LayoutInflater.from(sheet.getContext()), R.layout.sheet_booking_cancel);
        sheet.setContentView(root);
        track(sheet);
        View close = root.findViewById(R.id.closeCancelReasons);
        RadioGroup group = root.findViewById(R.id.cancelReasonGroup);
        if (manager) {
            ((RadioButton) group.findViewById(R.id.cancelReasonPlan)).setText(R.string.booking_cancel_manager_plan);
            ((RadioButton) group.findViewById(R.id.cancelReasonHealth)).setText(R.string.booking_cancel_manager_health);
        }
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
            int id = selected.getId();
            String code;
            if (id == R.id.cancelReasonPlan) code = "PERSONAL";
            else if (id == R.id.cancelReasonHealth) code = "HEALTH";
            else if (id == R.id.cancelReasonTransit) code = "TRANSPORT";
            else if (id == R.id.cancelReasonOther) code = "OTHER";
            else return;
            String memo = id == R.id.cancelReasonOther ? note.getText().toString().trim() : "";
            String text = memo.isEmpty() ? selected.getText().toString() : memo;
            sheet.setOnDismissListener(null);
            sheet.dismiss();
            popup(context, manager, text, () -> confirm.accept(code, memo));
        });
        sheet.show();
        BookingSelectorSheet.configure(sheet, 620);
    }
}
