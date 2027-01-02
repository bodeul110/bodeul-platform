package com.example.bodeul.ui.manager;

import android.app.Dialog;
import android.graphics.Bitmap;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.example.bodeul.R;
import com.example.bodeul.ui.common.DetailViews;

import java.util.function.Consumer;

/** 촬영본은 현재 단계에서만 대조한다. 적용해도 이전 화면에서 별도로 공유를 확인해야 한다. */
final class TicketPhotoReview {
    private TicketPhotoReview() {}

    static Dialog create(ManagerGuideActivity owner, Bitmap photo, Consumer<ReceptionTicket> apply) {
        var sheet = new Dialog(owner, R.style.Theme_Bodeul_SurfaceWindow);
        sheet.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        sheet.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        sheet.setContentView(R.layout.dialog_step_records);
        sheet.findViewById(R.id.stepRecordBack).setOnClickListener(v -> sheet.dismiss());
        ((TextView) sheet.findViewById(R.id.stepRecordTitle)).setText(R.string.guide_ticket_photo_title);
        LinearLayout body = sheet.findViewById(R.id.stepRecordContent);
        DetailViews.text(body, owner.getText(R.string.guide_reception_hero_title), R.style.FinalGuideHeading)
                .setGravity(Gravity.CENTER);
        var hint = DetailViews.text(body, owner.getText(R.string.guide_ticket_photo_manual), R.style.FinalGuideHelper);
        hint.setGravity(Gravity.CENTER);
        hint.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        DetailViews.space(body, 16);
        var image = new androidx.appcompat.widget.AppCompatImageView(body.getContext());
        image.setContentDescription(owner.getText(R.string.guide_ticket_photo));
        image.setImageBitmap(photo);
        image.setAdjustViewBounds(true);
        image.setSaveEnabled(false);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        body.addView(image, -1, -2);

        var row = new LinearLayout(body.getContext());
        var config = owner.getResources().getConfiguration();
        boolean stack = config.screenWidthDp < 350 || config.fontScale > 1.15f;
        row.setOrientation(stack ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        row.setBaselineAligned(false);
        DetailViews.space(body, 16);
        body.addView(row, -1, -2);
        EditText queue = field(row, true, stack);
        EditText wait = field(row, false, stack);
        DetailViews.space(body, 18);
        var confirm = DetailViews.action(body, R.string.guide_reception_apply, () -> {
            var number = queue.getText().toString().trim();
            var minutes = wait.getText().toString().trim();
            if (!number.matches("[A-Za-z]?-?[0-9]{1,5}") || number.startsWith("-")) {
                queue.setError(owner.getText(R.string.guide_ticket_photo_number_error));
                queue.requestFocus();
                return;
            }
            int parsed = ManagerGuideReceptionInputPolicy.parseWaitMinutes(minutes);
            if (parsed == 0) {
                wait.setError(owner.getText(R.string.guide_reception_wait_required));
                wait.requestFocus();
                return;
            }
            apply.accept(new ReceptionTicket(number, Integer.toString(parsed)));
            sheet.dismiss();
        });
        confirm.setId(R.id.ticketPhotoApply);

        if (KoreanDocumentReader.available()) {
            hint.setText(R.string.guide_photo_reading);
            // 키보드·접근성 자동 포커스와 실제 편집을 구분한다. 입력 후 지운 값도 덮어쓰지 않는다.
            var input = new android.text.TextWatcher() {
                boolean edited;
                @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence value, int start, int before, int count) {}
                @Override public void afterTextChanged(android.text.Editable value) { edited = true; }
            };
            queue.addTextChangedListener(input);
            wait.addTextChangedListener(input);
            KoreanDocumentReader.read(photo, ReceptionTicket::fromPrint).addOnCompleteListener(task -> {
                queue.removeTextChangedListener(input);
                wait.removeTextChangedListener(input);
                if (!sheet.isShowing()) return;
                ReceptionTicket ticket = task.isSuccessful() ? task.getResult() : null;
                if (ticket == null || input.edited || queue.length() + wait.length() != 0) {
                    hint.setText(R.string.guide_ticket_photo_manual);
                    return;
                }
                queue.setText(ticket.queue());
                wait.setText(ticket.minutes());
                hint.setText(ticket.minutes().isEmpty() ? R.string.guide_ticket_missing_time : R.string.guide_ticket_review);
            });
        }
        return sheet;
    }

    private static EditText field(LinearLayout parent, boolean number, boolean stack) {
        var context = parent.getContext();
        var panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundResource(R.drawable.bg_final_guide_input);
        int pad = DetailViews.dp(context, 12);
        panel.setPadding(pad, pad, pad, 0);
        var params = new LinearLayout.LayoutParams(stack ? -1 : 0, -2, stack ? 0f : 1f);
        if (!number) {
            if (stack) params.topMargin = DetailViews.dp(context, 10);
            else params.setMarginStart(DetailViews.dp(context, 10));
        }
        parent.addView(panel, params);
        int title = number ? R.string.guide_reception_queue_label : R.string.guide_reception_wait_label;
        var label = DetailViews.text(panel, context.getText(title), R.style.TextAppearance_BodeulFinal_Caption);
        DetailViews.muted(label);
        var field = new androidx.appcompat.widget.AppCompatEditText(context);
        field.setId(number ? R.id.ticketPhotoQueue : R.id.ticketPhotoWait);
        label.setLabelFor(field.getId());
        field.setSaveEnabled(false);
        field.setBackground(null);
        field.setMinHeight(context.getResources().getDimensionPixelSize(R.dimen.final_touch_target));
        field.setTextAppearance(R.style.FinalGuideSection);
        field.setHint(number ? R.string.guide_reception_queue_hint : R.string.guide_reception_wait_hint);
        field.setHintTextColor(context.getColor(R.color.final_text_hint));
        field.setSingleLine(true);
        field.setInputType(number ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS : InputType.TYPE_CLASS_NUMBER);
        field.setImeOptions(number ? EditorInfo.IME_ACTION_NEXT : EditorInfo.IME_ACTION_DONE);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            field.setImeOptions(field.getImeOptions() | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        }
        panel.addView(field, -1, -2);
        return field;
    }
}
