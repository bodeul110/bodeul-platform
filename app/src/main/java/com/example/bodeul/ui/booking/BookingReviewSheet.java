package com.example.bodeul.ui.booking;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.widget.ImageViewCompat;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.AppointmentReviewStars;
import com.example.bodeul.ui.common.DialogContent;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;

/** 세 항목 선택과 화면 표시만 담당한다. 저장할 때까지 0은 아직 고르지 않았다는 뜻이다. */
final class BookingReviewSheet {
    interface Listener {
        void save(AppointmentReviewStars stars);
        void reload();
        void closed();
    }

    private final Context context;
    private final BottomSheetDialog dialog;
    private final MaterialButton confirm;
    private final TextView message;
    private final View close;
    private final View manager;
    private final int[] scores;
    private final ImageButton[][] buttons = new ImageButton[3][5];
    private BottomSheetDialog managerDialog;
    private boolean saving;
    private boolean needsRefresh;

    BookingReviewSheet(Context context, String name, String contact, @Nullable Runnable managerProfile,
                       int[] scores, Listener listener) {
        this.context = context;
        this.scores = scores.clone();
        dialog = new BottomSheetDialog(context);
        View root = DialogContent.inflate(LayoutInflater.from(context), R.layout.sheet_booking_review);
        dialog.setContentView(root);
        dialog.setOnDismissListener(ignored -> listener.closed());
        close = root.findViewById(R.id.closeReviewSheet);
        close.setOnClickListener(view -> dialog.dismiss());
        confirm = root.findViewById(R.id.confirmBookingReview);
        message = root.findViewById(R.id.reviewMessage);
        ((TextView) root.findViewById(R.id.reviewHeading)).setText(context.getString(R.string.final_review_heading, name));
        ((TextView) root.findViewById(R.id.reviewManagerName)).setText(name);
        manager = root.findViewById(R.id.reviewManager);
        if (managerProfile == null && (contact.isEmpty() || name.equals(contact))) {
            root.findViewById(R.id.reviewManagerArrow).setVisibility(View.GONE);
        } else {
            manager.setContentDescription(context.getString(R.string.final_review_manager_info, name));
            manager.setOnClickListener(view -> {
                if (managerProfile != null) managerProfile.run();
                else showManager(name, contact);
            });
        }
        LinearLayout questions = root.findViewById(R.id.reviewQuestions);
        addQuestion(questions, 0, R.string.final_review_kindness, R.string.final_review_kindness_prompt);
        addQuestion(questions, 1, R.string.final_review_professionalism, R.string.final_review_professionalism_prompt);
        addQuestion(questions, 2, R.string.final_review_communication, R.string.final_review_communication_prompt);
        confirm.setOnClickListener(view -> {
            if (saving) return;
            if (needsRefresh) {
                listener.reload();
                return;
            }
            if (!complete()) return;
            saving = true;
            render();
            listener.save(new AppointmentReviewStars(this.scores[0], this.scores[1], this.scores[2]));
        });
        render();
    }

    private void addQuestion(LinearLayout questions, int index, int category, int prompt) {
        LayoutInflater inflater = LayoutInflater.from(context);
        View card = inflater.inflate(R.layout.item_booking_review_question, questions, false);
        ((TextView) card.findViewById(R.id.reviewCategory)).setText(category);
        ((TextView) card.findViewById(R.id.reviewQuestion)).setText(prompt);
        LinearLayout row = card.findViewById(R.id.reviewStarRow);
        for (int i = 0; i < buttons[index].length; i++) {
            int score = i + 1;
            ImageButton star = (ImageButton) inflater.inflate(R.layout.item_booking_review_star, row, false);
            star.setContentDescription(context.getString(R.string.final_review_score, context.getString(category), score));
            star.setOnClickListener(view -> {
                if (saving || needsRefresh) return;
                scores[index] = score;
                render();
            });
            row.addView(star);
            buttons[index][i] = star;
        }
        questions.addView(card);
    }

    private boolean complete() {
        return scores[0] > 0 && scores[1] > 0 && scores[2] > 0;
    }

    private void render() {
        ColorStateList empty = ColorStateList.valueOf(context.getColor(R.color.final_line));
        for (int category = 0; category < buttons.length; category++) {
            for (int i = 0; i < buttons[category].length; i++) {
                ImageButton star = buttons[category][i];
                star.setEnabled(!saving && !needsRefresh);
                star.setSelected(i + 1 == scores[category]);
                ImageViewCompat.setImageTintList(star, i < scores[category] ? null : empty);
            }
        }
        confirm.setEnabled(!saving && (needsRefresh || complete()));
        confirm.setBackgroundTintList(ColorStateList.valueOf(context.getColor(
                confirm.isEnabled() ? R.color.final_brand_primary : R.color.final_review_disabled)));
        confirm.setTextColor(context.getColor(
                confirm.isEnabled() ? R.color.final_text_on_primary : R.color.final_text_secondary));
        confirm.setText(needsRefresh ? R.string.final_review_reload : R.string.final_booking_completion_confirm);
        manager.setEnabled(!saving);
        close.setEnabled(!saving);
        dialog.setCancelable(!saving);
        dialog.getBehavior().setDraggable(!saving);
        message.setVisibility(saving || needsRefresh ? View.VISIBLE : View.GONE);
        message.setTextColor(context.getColor(saving ? R.color.final_text_secondary : R.color.final_text_error));
        message.setText(saving ? R.string.final_review_loading : R.string.final_review_retry);
    }

    private void showManager(String name, String contact) {
        if (managerDialog != null && managerDialog.isShowing()) return;
        managerDialog = new BottomSheetDialog(context);
        View root = DialogContent.inflate(LayoutInflater.from(context), R.layout.sheet_review_manager);
        ((TextView) root.findViewById(R.id.reviewManagerTitle)).setText(name);
        ((TextView) root.findViewById(R.id.reviewManagerInformation)).setText(contact);
        root.findViewById(R.id.closeReviewManager).setOnClickListener(view -> managerDialog.dismiss());
        managerDialog.setContentView(root);
        managerDialog.show();
    }

    void show() {
        dialog.show();
        BookingSelectorSheet.configure(dialog, 820, 0);
    }

    @Nullable int[] draft() {
        return saving || needsRefresh ? null : scores.clone();
    }

    void showFailure() {
        saving = false;
        needsRefresh = true;
        render();
    }

    void dismiss() {
        dialog.setOnDismissListener(null);
        if (managerDialog != null) managerDialog.dismiss();
        dialog.dismiss();
    }
}
