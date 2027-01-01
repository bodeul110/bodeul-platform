package com.example.bodeul.ui.profile;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.example.bodeul.R;
import com.example.bodeul.data.PreviewCardWallet;
import com.example.bodeul.domain.model.BookingPaymentMethod;
import com.example.bodeul.ui.booking.BookingPresentationFormatter;
import com.example.bodeul.ui.common.DetailViews;

import java.util.List;
import java.util.function.Consumer;

final class PaymentHistoryView {
    private PaymentHistoryView() {}

    static void bind(LinearLayout parent, List<PaymentHistoryEntry> entries, PreviewCardWallet wallet,
                     Consumer<String> open) {
        Context context = parent.getContext();
        if (entries.isEmpty()) {
            DetailViews.space(parent, 28);
            TextView empty = DetailViews.text(parent, context.getString(R.string.batch_payment_none),
                    R.style.FinalProfileBody);
            empty.setGravity(Gravity.CENTER);
            DetailViews.muted(empty);
            return;
        }
        DetailViews.space(parent, 5);
        caption(parent, context.getString(R.string.payment_history_info));
        BookingPresentationFormatter format = new BookingPresentationFormatter(context);
        for (PaymentHistoryEntry item : entries) {
            LinearLayout row = DetailViews.column(parent, false);
            int inset = DetailViews.dp(context, 20);
            row.setPadding(0, inset, 0, inset);
            row.setFocusable(true);
            TypedValue background = new TypedValue();
            if (context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, background, true)) {
                row.setBackgroundResource(background.resourceId);
            }
            row.setOnClickListener(v -> open.accept(item.id()));

            if (item.method() != BookingPaymentMethod.UNKNOWN) {
                TextView method = caption(row, format.toPaymentMethodLabel(item.method().name()));
                method.getLayoutParams().width = LinearLayout.LayoutParams.WRAP_CONTENT;
                method.setBackgroundResource(R.drawable.bg_payment_history_method);
                method.setTextSize(12);
                int pad = DetailViews.dp(context, 5);
                method.setPadding(pad, pad / 2, pad, pad / 2);
                DetailViews.space(row, 4);
            }
            String hospital = item.hospital().isEmpty() ? context.getString(R.string.batch_reservation) : item.hospital();
            String label = item.manager().isEmpty() ? hospital : item.manager();
            if (!item.manager().isEmpty() && !label.endsWith(context.getString(R.string.final_profile_manager))) {
                label = context.getString(R.string.final_booking_status_manager_name, label);
            }
            String price = item.price() > 0 ? format.formatPrice(item.price())
                    : context.getString(R.string.payment_history_price_missing);
            addHeadline(row, label, price);
            DetailViews.space(row, 4);
            String status = format.toPaymentStatusLabel(item.status().name());
            int refund = item.status().simulatedRefund(item.canceled(), item.price());
            if (wallet != null && refund > 0) {
                status = context.getString(R.string.preview_refund_history, format.formatPrice(refund));
            } else if (item.canceled()) {
                status = item.obsoleteAfterCancellation() ? context.getString(R.string.payment_history_canceled)
                        : context.getString(R.string.payment_history_canceled_status, status);
            }
            caption(row, status);
            if (wallet != null && item.method() == BookingPaymentMethod.CARD && item.status().isPreview()) {
                String card = wallet.receipt(item.id());
                if (card != null) caption(row, card);
            }
            if (!item.manager().isEmpty() && !item.hospital().isEmpty()) caption(row, hospital);
            if (!item.meeting().isEmpty()) {
                caption(row, context.getString(R.string.payment_history_meeting, item.meeting()));
            }
            DetailViews.line(parent);
        }
    }

    private static void addHeadline(LinearLayout row, String label, String price) {
        LinearLayout heading = DetailViews.column(row, false);
        TextView name = DetailViews.text(heading, label, R.style.FinalHomeTitle);
        TextView amount = DetailViews.text(heading, price, R.style.FinalHomeTitle);
        name.setTextSize(16);
        amount.setTextSize(16);
        amount.setTextColor(amount.getContext().getColor(R.color.final_text_accent_accessible));
        arrange(heading, name, amount, 0);
    }

    // 제목과 부가 정보가 함께 들어갈 때만 오른쪽 정렬한다. 확대 글씨나 긴 이름은 다음 줄로 내린다.
    static void arrange(LinearLayout heading, TextView left, TextView right, int extraInsetDp) {
        Context context = heading.getContext();
        int available = DetailViews.dp(context, context.getResources().getConfiguration().screenWidthDp - 30 - extraInsetDp);
        if (left.getPaint().measureText(left.getText().toString()) + right.getPaint().measureText(right.getText().toString())
                + DetailViews.dp(context, 12) <= available) {
            heading.setOrientation(LinearLayout.HORIZONTAL);
            heading.setGravity(Gravity.CENTER_VERTICAL);
            left.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            right.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        }
    }

    private static TextView caption(LinearLayout row, String text) {
        TextView view = DetailViews.text(row, text, R.style.FinalSettingsValue);
        view.setTextSize(13);
        DetailViews.muted(view);
        return view;
    }
}
