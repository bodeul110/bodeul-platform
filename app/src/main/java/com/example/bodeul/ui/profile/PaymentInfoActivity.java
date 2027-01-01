package com.example.bodeul.ui.profile;

import android.content.Context;
import android.content.Intent;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.ProgressBar;
import com.example.bodeul.R;
import com.example.bodeul.data.BookingRepository;
import com.example.bodeul.data.PreviewCardWallet;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.ServiceLocator;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.booking.BookingStatusActivity;
import com.example.bodeul.ui.common.DetailViews;
import java.util.List;

public class PaymentInfoActivity extends SettingsDetailActivity {
    public static Intent createIntent(Context c) { return new Intent(c, PaymentInfoActivity.class); }
    protected BookingRepository bookings() { return ServiceLocator.provideBookingRepository(this); }
    @Override protected int titleResource() { return R.string.final_profile_payment; }
    @Override protected void showUser(User current, int attempt) {
        ready();
        content.setGravity(Gravity.TOP);
        PreviewCardWallet wallet = PreviewCardWallet.open(this, current);
        renderMethods(wallet);
        DetailViews.space(content, 32);
        DetailViews.text(content, getString(R.string.batch_payment_history), R.style.FinalHomeTitle);
        LinearLayout history = DetailViews.column(content, false);
        if (current.getRole() != UserRole.PATIENT) {
            DetailViews.text(history, getString(R.string.batch_payment_patient_only), R.style.FinalProfileBody);
            return;
        }
        ProgressBar spinner = new ProgressBar(this);
        history.addView(spinner, DetailViews.dp(this, 36), DetailViews.dp(this, 36));
        bookings().getMyAppointmentRequests(current, new RepositoryCallback<List<AppointmentRequest>>() {
            @Override public void onSuccess(List<AppointmentRequest> rows) {
                if (!isCurrent(attempt)) return;
                history.removeAllViews();
                if (rows == null) {
                    onError("");
                    return;
                }
                PaymentHistoryView.bind(history, PaymentHistoryEntry.from(rows), wallet, id -> {
                    if (isCurrent(attempt)) startActivity(BookingStatusActivity.createIntent(PaymentInfoActivity.this, id));
                });
            }
            @Override public void onError(String ignored) {
                if (!isCurrent(attempt)) return;
                history.removeAllViews();
                DetailViews.text(history, getString(R.string.batch_data_error), R.style.FinalProfileBody);
                DetailViews.action(history, R.string.final_profile_retry, PaymentInfoActivity.this::reload);
            }
        });
    }

    private void renderMethods(PreviewCardWallet wallet) {
        LinearLayout card = DetailViews.column(content, false);
        card.setBackgroundResource(R.drawable.bg_final_guide_outline);
        int inset = DetailViews.dp(this, 15);
        card.setPadding(inset, inset, inset, inset);
        LinearLayout heading = DetailViews.column(card, false);
        TextView title = DetailViews.text(heading, getString(R.string.batch_payment_methods), R.style.FinalHomeTitle);
        title.setTextSize(17);
        title.setTextColor(getColor(R.color.final_text_accent_accessible));
        TextView more = DetailViews.text(heading, getString(wallet == null
                ? R.string.batch_payment_card : R.string.preview_card_add), R.style.FinalSettingsValue);
        more.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        more.setTextColor(getColor(R.color.final_text_secondary));
        more.setPaintFlags(more.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
        more.setMinHeight(DetailViews.dp(this, 48));
        more.setFocusable(true);
        more.setOnClickListener(v -> {
            if (wallet == null) message(R.string.batch_payment_card, R.string.payment_card_guide);
            else if (wallet.cards().size() >= PreviewCardWallet.LIMIT) message(R.string.preview_card_add, R.string.preview_card_limit);
            else startActivity(PreviewCardActivity.intent(this, null));
        });
        PaymentHistoryView.arrange(heading, title, more, 30);
        DetailViews.space(card, 8);
        if (wallet != null) {
            PreviewCardRows.show(this, card, wallet);
            return;
        }
        LinearLayout row = DetailViews.column(card, false);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        DetailViews.image(row, R.drawable.bodeul_final_empty_card, 48);
        TextView subtitle = DetailViews.text(row, getString(R.string.batch_payment_card_unavailable),
                R.style.FinalSettingsValue);
        subtitle.setPadding(DetailViews.dp(this, 12), 0, 0, 0);
        DetailViews.muted(subtitle);
    }
}
