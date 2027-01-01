package com.example.bodeul.ui.profile;

import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.example.bodeul.R;
import com.example.bodeul.domain.model.AccountSignInInfo;
import com.example.bodeul.domain.model.AccountSignInInfo.Provider;
import com.example.bodeul.domain.model.MemberChoices;
import java.util.EnumMap;

final class AccountSettingsBinder {
    interface Actions { void changePassword(); void resetPassword(); void consent(MemberChoices.Field field); void link(Provider provider); void withdraw(); }
    private final TextView collection, marketing, withdraw, status;
    private final TextView password;
    private final TextView resetMail;
    private final EnumMap<Provider, View> providers = new EnumMap<>(Provider.class);

    AccountSettingsBinder(LinearLayout parent, AccountSignInInfo info, Actions actions) {
        View root = LayoutInflater.from(parent.getContext()).inflate(R.layout.include_account_settings_detail, parent, false);
        parent.addView(root);
        TextView email = root.findViewById(R.id.accountSettingsEmail);
        email.setText(info.getEmail().isEmpty() ? parent.getContext().getString(R.string.final_profile_unknown) : info.getEmail());
        password = root.findViewById(R.id.buttonAccountPassword);
        password.setOnClickListener(view -> actions.changePassword());
        resetMail = root.findViewById(R.id.buttonAccountResetMail);
        resetMail.setOnClickListener(view -> actions.resetPassword());
        root.findViewById(R.id.accountPasswordSection).setVisibility(info.canResetPassword() ? View.VISIBLE : View.GONE);
        Provider primary = info.getPrimaryProvider();
        if (primary != Provider.EMAIL) {
            TextView providerName = root.findViewById(R.id.accountProviderName);
            providerName.setText(label(primary));
            providerName.setVisibility(View.VISIBLE);
            bindIcon(root.findViewById(R.id.accountProviderIcon), primary);
            email.setTextAppearance(R.style.FinalSettingsLabel);
            email.setTextColor(parent.getContext().getColor(R.color.final_text_secondary));
            View card = root.findViewById(R.id.accountEmailCard);
            int verticalPadding = Math.round(20 * parent.getResources().getDisplayMetrics().density);
            card.setPaddingRelative(card.getPaddingStart(), verticalPadding, card.getPaddingEnd(), verticalPadding);
            root.findViewById(R.id.accountProviderState).setVisibility(primary == Provider.UNKNOWN ? View.GONE : View.VISIBLE);
        }
        collection = root.findViewById(R.id.buttonAccountPrivacyConsent);
        marketing = root.findViewById(R.id.buttonAccountMarketingConsent);
        withdraw = root.findViewById(R.id.buttonAccountWithdraw);
        status = root.findViewById(R.id.memberChoiceStatus);
        collection.setOnClickListener(view -> actions.consent(MemberChoices.Field.COLLECTION));
        marketing.setOnClickListener(view -> actions.consent(MemberChoices.Field.PROMOTIONS));
        withdraw.setOnClickListener(view -> actions.withdraw());
        if (info.has(Provider.EMAIL)) {
            root.findViewById(R.id.accountLinkSection).setVisibility(View.VISIBLE);
            LinearLayout rows = root.findViewById(R.id.accountProviderRows);
            for (Provider provider : new Provider[]{Provider.KAKAO, Provider.GOOGLE, Provider.APPLE}) {
                View row = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_account_provider, rows, false);
                bindIcon(row.findViewById(R.id.providerRowIcon), provider);
                ((TextView) row.findViewById(R.id.providerRowName)).setText(label(provider));
                TextView state = row.findViewById(R.id.providerRowState);
                providers.put(provider, row);
                if (info.canManage(provider)) {
                    state.setText(info.has(provider) ? R.string.google_link_disconnect : R.string.google_link_start);
                    state.setPaintFlags(state.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
                    state.setTextColor(parent.getContext().getColor(R.color.final_text_accent_accessible));
                } else {
                    state.setText(info.has(provider)
                            ? R.string.final_settings_link_complete : R.string.final_settings_link_pending);
                }
                state.setTag(state.getText());
                row.setOnClickListener(view -> actions.link(provider));
                rows.addView(row);
            }
        }
    }
    void setSending(boolean sending, Provider linking) {
        password.setEnabled(!sending && linking == null);
        resetMail.setEnabled(!sending && linking == null);
        resetMail.setText(sending ? R.string.final_settings_password_sending : R.string.account_password_mail);
        for (var item : providers.entrySet()) {
            View row = item.getValue();
            row.setEnabled(!sending && linking == null);
            TextView state = row.findViewById(R.id.providerRowState);
            if (linking == item.getKey()) state.setText(R.string.google_link_wait);
            else state.setText((CharSequence) state.getTag());
        }
    }
    void choices(MemberChoices state, int message) {
        boolean pending = state != null && state.withdrawalRequested();
        boolean ready = message == 0 || message == R.string.preview_choice_retry;
        bindChoice(collection, state == null ? null : state.collection(), ready && !pending);
        bindChoice(marketing, state == null ? null : state.promotions(), ready && !pending);
        withdraw.setText(pending ? R.string.preview_withdraw_cancel : R.string.preview_withdraw_request);
        withdraw.setEnabled(ready);
        status.setVisibility(message != 0 || pending ? View.VISIBLE : View.GONE);
        if (message != 0 || pending) status.setText(message == 0 ? R.string.preview_choice_pending : message);
        status.setOnClickListener(message == R.string.preview_choice_retry ? v -> collection.performClick() : null);
    }
    private void bindChoice(TextView row, Boolean enabled, boolean actionable) {
        row.setEnabled(actionable);
        row.setCompoundDrawablesRelativeWithIntrinsicBounds(enabled == null ? 0 :
                enabled ? R.drawable.signup_checked : R.drawable.signup_unchecked, 0, R.drawable.final_settings_arrow_next_black, 0);
        row.setCompoundDrawablePadding(Math.round(8 * row.getResources().getDisplayMetrics().density));
        row.setContentDescription(enabled == null ? null : row.getContext().getString(R.string.preview_choice_state,
                row.getText(), row.getContext().getString(enabled ? R.string.preview_choice_yes : R.string.preview_choice_no)));
    }
    static int label(Provider provider) {
        switch (provider) {
            case EMAIL: return R.string.final_settings_provider_email;
            case GOOGLE: return R.string.final_settings_provider_google;
            case KAKAO: return R.string.final_settings_provider_kakao;
            case NAVER: return R.string.final_settings_provider_naver;
            case APPLE: return R.string.final_settings_provider_apple;
            default: return R.string.final_settings_login_unknown;
        }
    }
    private static void bindIcon(ImageView icon, Provider provider) {
        icon.setVisibility(View.VISIBLE);
        int padding = Math.round(6 * icon.getResources().getDisplayMetrics().density);
        switch (provider) {
            case KAKAO: icon.setImageResource(R.drawable.bodeul_final_kakao); break;
            case GOOGLE:
                icon.setBackgroundResource(R.drawable.bodeul_final_google_background);
                icon.setImageResource(R.drawable.bodeul_final_google_mark);
                icon.setPadding(padding, padding, padding, padding);
                break;
            case APPLE:
                icon.setBackgroundResource(R.drawable.bodeul_final_apple_background);
                icon.setImageResource(R.drawable.bodeul_final_apple_mark);
                icon.setPadding(padding, padding, padding, padding);
                break;
            default: icon.setVisibility(View.GONE);
        }
    }
}
