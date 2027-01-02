package com.example.bodeul.ui.profile;

import android.view.Gravity;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.example.bodeul.R;
import com.example.bodeul.data.PreviewCardWallet;
import com.example.bodeul.data.PreviewCardWallet.Card;
import com.example.bodeul.ui.common.DetailViews;
import com.example.bodeul.ui.common.FinalActionDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;

final class PreviewCardRows {
    private PreviewCardRows() {}

    static void show(PaymentInfoActivity screen, LinearLayout parent, PreviewCardWallet wallet) {
        List<Card> cards = wallet.cards();
        String[] issuers = screen.getResources().getStringArray(R.array.preview_card_issuers);
        for (Card card : cards) {
            LinearLayout row = DetailViews.column(parent, false);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundResource(R.drawable.bg_final_guide_input);
            int pad = DetailViews.dp(screen, 12);
            row.setPadding(pad, pad, 0, pad);
            DetailViews.image(row, R.drawable.bodeul_final_empty_card, 32);
            LinearLayout body = DetailViews.column(row, false);
            body.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            body.setPadding(pad, 0, 0, 0);
            LinearLayout heading = DetailViews.column(body, false);
            heading.setOrientation(LinearLayout.HORIZONTAL);
            heading.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = DetailViews.text(heading, issuers[card.issuer()], R.style.FinalHomeTitle);
            title.setTextSize(16);
            title.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
            if (card == cards.get(0)) {
                TextView badge = DetailViews.text(heading, screen.getString(R.string.preview_card_default), R.style.FinalSettingsValue);
                badge.setTextSize(12);
                badge.setTextColor(screen.getColor(R.color.final_text_accent_accessible));
                badge.setPadding(pad / 2, 0, 0, 0);
            }
            DetailViews.space(body, 4);
            DetailViews.muted(DetailViews.text(body, screen.getString(R.string.preview_card_suffix, card.digits()),
                    R.style.FinalSettingsValue));
            ImageButton menu = new androidx.appcompat.widget.AppCompatImageButton(screen);
            menu.setImageResource(R.drawable.ic_figma_more_vertical);
            menu.setContentDescription(screen.getString(R.string.preview_card_more, wallet.label(card)));
            menu.setBackgroundResource(android.R.color.transparent);
            row.addView(menu, DetailViews.dp(screen, 48), DetailViews.dp(screen, 48));
            menu.setOnClickListener(v -> options(screen, wallet, card, card == cards.get(0)));
            DetailViews.space(parent, 8);
        }
        DetailViews.muted(DetailViews.text(parent, screen.getString(cards.isEmpty()
                ? R.string.preview_card_empty : R.string.preview_card_info), R.style.FinalSettingsValue));
    }

    private static void options(PaymentInfoActivity screen, PreviewCardWallet wallet, Card card, boolean primary) {
        String[] labels = {screen.getString(R.string.preview_card_edit), screen.getString(R.string.preview_card_remove),
                screen.getString(R.string.preview_card_default_set)};
        screen.dialog = new MaterialAlertDialogBuilder(screen).setTitle(wallet.label(card))
                .setItems(primary ? java.util.Arrays.copyOf(labels, 1) : labels, (dialog, index) -> {
                    if (index == 0) screen.startActivity(PreviewCardActivity.intent(screen, card));
                    else if (index == 1) {
                        screen.dialog = FinalActionDialog.show(screen, R.string.preview_card_remove,
                                R.string.preview_card_remove_confirm, R.string.preview_card_remove_action, () -> {
                                    boolean removed = wallet.remove(card);
                                    screen.reload();
                                    if (!removed) screen.message(R.string.preview_card_remove, R.string.preview_card_stale);
                                });
                    } else {
                        wallet.save(card, card, true);
                        screen.reload();
                    }
                }).show();
    }
}
