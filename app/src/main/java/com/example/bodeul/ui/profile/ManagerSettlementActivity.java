package com.example.bodeul.ui.profile;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.widget.AppCompatEditText;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.data.BookingRepository;
import com.example.bodeul.data.PreviewSettlementStore;
import com.example.bodeul.ui.common.FinalActionDialog;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.ServiceLocator;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.PreviewSettlement;
import com.example.bodeul.domain.model.PreviewSettlement.Bank;
import com.example.bodeul.domain.model.PreviewSettlement.Wallet;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.common.DetailViews;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;
import java.util.function.Consumer;

import static com.example.bodeul.ui.common.DetailViews.dp;
import static com.example.bodeul.ui.profile.SettlementHistoryView.caption;

/** 통합 개발 앱의 매니저 전용 모의 정산. 실제 은행이나 지급 시스템에 연결하지 않는다. */
public class ManagerSettlementActivity extends SettingsDetailActivity {
    private PreviewSettlementStore store;
    private LinearLayout footer;
    private TextView title;
    private Wallet wallet;
    private Wallet legacy;
    private PreviewSettlement settlement;
    private boolean history;
    private boolean busy;
    private Bank chosen;
    private final OnBackPressedCallback detailBack = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() {
            if (!busy) home();
        }
    };

    static boolean enabled() {
        return BuildConfig.DEBUG && BuildConfig.INTEGRATED_PREVIEW && BuildConfig.MATCH_PAYMENT_PREVIEW;
    }

    public static Intent createIntent(Context context) {
        return new Intent(context, ManagerSettlementActivity.class);
    }

    protected BookingRepository bookings() { return ServiceLocator.provideBookingRepository(this); }
    @Override protected int titleResource() { return R.string.settlement_preview_title; }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        store = new PreviewSettlementStore(this);
        title = findViewById(R.id.settingsDetailTitle);
        footer = DetailViews.column(findViewById(R.id.settingsDetailRoot), false);
        int gutter = dp(this, 15);
        footer.setPadding(gutter, 0, gutter, gutter);
        ViewCompat.setOnApplyWindowInsetsListener(footer, (v, insets) -> {
            int keyboard = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
            int bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom;
            v.setPadding(gutter, 0, gutter, gutter + Math.max(0, keyboard - bottom));
            return insets;
        });
        getOnBackPressedDispatcher().addCallback(this, detailBack);
        findViewById(R.id.buttonSettingsDetailBack).setOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
    }

    @Override protected void onPrivateStateCleared() {
        wallet = null;
        legacy = null;
        settlement = null;
        chosen = null;
        busy = false;
        history = false;
        detailBack.setEnabled(false);
        footer.removeAllViews();
        title.setText(titleResource());
    }

    @Override protected void showUser(User current, int attempt) {
        if (!enabled() || current.getRole() != UserRole.MANAGER) {
            finish();
            return;
        }
        requestIncome(current, attempt, income -> bookings().getPreviewWallet(current, new RepositoryCallback<Wallet>() {
            @Override public void onSuccess(Wallet saved) {
                if (!isCurrent(attempt)) return;
                wallet = saved;
                settlement = income;
                store.load(current.getId(), new RepositoryCallback<>() {
                    @Override public void onSuccess(Wallet archive) {
                        if (!isCurrent(attempt)) return;
                        legacy = archive;
                        ready();
                        home();
                    }
                    @Override public void onError(String ignored) { onSuccess(null); }
                });
            }
            @Override public void onError(String ignored) { failed(attempt); }
        }));
    }

    private void requestIncome(User manager, int attempt, Consumer<PreviewSettlement> done) {
        bookings().getMyAppointmentRequests(manager, new RepositoryCallback<List<AppointmentRequest>>() {
            @Override public void onSuccess(List<AppointmentRequest> rows) {
                if (!isCurrent(attempt)) return;
                final PreviewSettlement summary;
                try {
                    summary = PreviewSettlement.from(rows);
                } catch (IllegalArgumentException invalid) {
                    failed(attempt);
                    return;
                }
                done.accept(summary);
            }
            @Override public void onError(String ignored) { failed(attempt); }
        });
    }

    private void failed(int attempt) {
        if (!isCurrent(attempt)) return;
        ready();
        dismissDialog();
        content.removeAllViews();
        onPrivateStateCleared();
        caption(content, getString(R.string.settlement_preview_error));
        DetailViews.action(content, R.string.final_profile_retry, this::reload);
    }

    private void page(int label) {
        dismissDialog();
        detailBack.setEnabled(label != titleResource());
        title.setText(label);
        content.removeAllViews();
        footer.removeAllViews();
        ((ScrollView) findViewById(R.id.settingsDetailScroll)).scrollTo(0, 0);
        var keyboard = ViewCompat.getWindowInsetsController(content);
        if (keyboard != null) keyboard.hide(WindowInsetsCompat.Type.ime());
    }

    private Button action(int label, Runnable onClick) {
        Button button = DetailViews.action(footer, label, onClick);
        button.getLayoutParams().width = LinearLayout.LayoutParams.MATCH_PARENT;
        button.setMinHeight(dp(this, 56));
        return button;
    }

    private String bank(Bank value) {
        return getResources().getStringArray(R.array.settlement_preview_banks)[value.ordinal()];
    }

    @androidx.annotation.StringRes
    private static int demoLabel(Bank value) {
        return switch (value) {
            case BLUE -> R.string.settlement_demo_blue;
            case GREEN -> R.string.settlement_demo_green;
            case ORANGE -> R.string.settlement_demo_orange;
            case PURPLE -> R.string.settlement_demo_purple;
        };
    }

    private String money(long value) { return getString(R.string.settlement_preview_won, value); }

    private void home() {
        page(titleResource());
        long available = settlement.available(wallet);
        boolean known = !settlement.truncated() && available >= 0;
        LinearLayout panel = DetailViews.column(content, false);
        panel.setBackgroundResource(R.drawable.bg_final_guide_outline);
        panel.setElevation(dp(this, 3));
        int pad = dp(this, 15);
        panel.setPadding(pad, pad, pad, pad);
        LinearLayout heading = DetailViews.column(panel, false);
        heading.setOrientation(LinearLayout.HORIZONTAL);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        DetailViews.image(heading, R.drawable.bodeul_logo_mark, 18);
        caption(heading, getString(R.string.settlement_preview_balance)).setPadding(dp(this, 5), 0, 0, 0);
        DetailViews.space(panel, 6);
        DetailViews.text(panel, known ? money(available) : getString(R.string.settlement_preview_unconfirmed),
                R.style.FinalHomeTitle).setTextSize(22);

        LinearLayout row = DetailViews.column(panel, false);
        row.setBackgroundColor(getColor(R.color.final_guide_light_blue));
        Bank bank = wallet.bank();
        String info = bank == null ? getString(R.string.settlement_preview_bank) : bank(bank) + " · " + getString(demoLabel(bank));
        TextView change = caption(row, info);
        TextView edit = caption(row, getString(bank == null ? R.string.settlement_preview_choose : R.string.settlement_preview_change));
        edit.setPaintFlags(edit.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
        edit.setGravity(Gravity.CENTER_VERTICAL);
        edit.setTextColor(getColor(R.color.final_text_accent_accessible));
        edit.setMinHeight(dp(this, 48));
        edit.setFocusable(true);
        edit.setOnClickListener(v -> editBank());
        PaymentHistoryView.arrange(row, change, edit, 30);
        DetailViews.space(content, 10);
        caption(content, getString(known ? R.string.settlement_preview_info
                : settlement.truncated() ? R.string.settlement_preview_partial : R.string.settlement_preview_mismatch));
        new SettlementHistoryView(content, settlement, wallet, legacy).bind(history, next -> history = next);
        action(R.string.settlement_preview_request, this::withdraw).setEnabled(known && settlement.canWithdraw(wallet, 1_000));
    }

    private void editBank() {
        chosen = wallet.bank();
        page(R.string.settlement_preview_change);
        caption(content, getString(R.string.settlement_preview_choose));
        TextView picker = field();
        picker.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.bodeul_final_booking_dropdown_down, 0);
        picker.setFocusable(true);
        DetailViews.space(content, 26);
        caption(content, getString(R.string.settlement_preview_number));
        TextView number = field();
        caption(content, getString(R.string.settlement_preview_fake));
        Button save = action(R.string.settlement_preview_save, () -> submit(chosen, 0));
        Runnable bind = () -> {
            picker.setText(chosen == null ? getString(R.string.settlement_preview_choose) : bank(chosen));
            if (chosen == null) number.setText(null);
            else number.setText(demoLabel(chosen));
            save.setEnabled(chosen != null && chosen != wallet.bank());
        };
        bind.run();
        picker.setOnClickListener(v -> {
            if (busy) return;
            dialog = new MaterialAlertDialogBuilder(this).setTitle(R.string.settlement_preview_choose)
                    .setItems(R.array.settlement_preview_banks, (d, which) -> {
                        chosen = Bank.values()[which];
                        bind.run();
                    }).setNegativeButton(android.R.string.cancel, null).show();
        });
    }

    private TextView field() {
        DetailViews.space(content, 10);
        TextView value = DetailViews.text(content, "", R.style.FinalProfileBody);
        value.setGravity(Gravity.CENTER_VERTICAL);
        value.setMinHeight(dp(this, 50));
        value.setPaddingRelative(dp(this, 15), 0, dp(this, 15), 0);
        value.setBackgroundResource(R.drawable.bg_final_guide_input);
        return value;
    }

    private void withdraw() {
        page(R.string.settlement_preview_request);
        long available = settlement.available(wallet);
        DetailViews.text(content, getString(R.string.settlement_preview_apply), R.style.FinalHomeTitle);
        caption(content, getString(R.string.settlement_preview_no_transfer));
        DetailViews.space(content, 14);
        TextView balance = field();
        balance.setText(getString(R.string.settlement_preview_balance_line, money(available)));
        balance.setBackgroundColor(getColor(R.color.final_guide_light_blue));
        DetailViews.space(content, 22);
        DetailViews.line(content);
        DetailViews.space(content, 22);
        LinearLayout box = DetailViews.column(content, false);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setBackgroundResource(R.drawable.bg_final_guide_input);
        AppCompatEditText input = new AppCompatEditText(this);
        input.setId(R.id.previewSettlementAmount);
        input.setSaveEnabled(false);
        input.setHint(R.string.settlement_preview_amount);
        input.setTextSize(14);
        input.setBackground(null);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12)});
        input.setSingleLine();
        input.setMinHeight(dp(this, 50));
        input.setPadding(dp(this, 15), 0, dp(this, 10), 0);
        box.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        TextView won = caption(box, getString(R.string.settlement_preview_unit_won));
        won.setPadding(0, 0, dp(this, 15), 0);
        won.getLayoutParams().width = -2;
        TextView warning = caption(content, "");
        warning.setTextColor(getColor(R.color.final_text_error));
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        LinearLayout options = new LinearLayout(this);
        scroll.addView(options);
        content.addView(scroll, -1, -2);
        for (int step : new int[]{1_000, 5_000, 10_000, 50_000, 100_000, 0}) {
            TextView chip = (TextView) LayoutInflater.from(this).inflate(R.layout.item_batch_filter, options, false);
            chip.setText(step == 0 ? getString(R.string.settlement_preview_all) : money(step));
            chip.setOnClickListener(v -> {
                long next = step == 0 ? available : value(input) + step;
                if (next > available) {
                    warning.setText(R.string.settlement_preview_over);
                    return;
                }
                input.setText(String.format(java.util.Locale.ROOT, "%d", next));
                input.setSelection(input.length());
            });
            options.addView(chip);
        }
        Button send = action(R.string.settlement_preview_request, () -> confirm(value(input)));
        send.setEnabled(false);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (wallet == null || busy) return;
                long amount = value(input);
                boolean valid = settlement.canWithdraw(wallet, amount);
                send.setEnabled(valid);
                warning.setText(valid || s.length() == 0 ? "" : getString(amount > available
                        ? R.string.settlement_preview_over : R.string.settlement_preview_step));
            }
        });
        input.requestFocus();
        input.post(() -> {
            var keyboard = ViewCompat.getWindowInsetsController(input);
            if (keyboard != null && input.hasFocus()) keyboard.show(WindowInsetsCompat.Type.ime());
        });
    }

    private static long value(TextView field) {
        try { return Long.parseLong(field.getText().toString()); }
        catch (NumberFormatException ignored) { return 0; }
    }

    private void confirm(long amount) {
        if (busy || !settlement.canWithdraw(wallet, amount)) return;
        dismissDialog();
        dialog = new MaterialAlertDialogBuilder(this).setTitle(R.string.settlement_preview_request)
                .setMessage(getString(R.string.settlement_preview_confirm, bank(wallet.bank()), money(amount)))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.permission_guide_confirm, (d, w) -> submit(null, amount)).show();
    }

    // 확인창 이후에도 동일한 계정·수익 내역·서버 지갑 버전일 때만 기록한다.
    private void submit(Bank bank, long amount) {
        if (busy || wallet == null || (bank == null && !settlement.canWithdraw(wallet, amount))) return;
        busy = true;
        int attempt = currentAttempt();
        String uid = user.getId();
        Wallet expected = wallet;
        footer.removeAllViews();
        content.removeAllViews();
        findViewById(R.id.settingsDetailProgress).setVisibility(View.VISIBLE);
        auth.getCurrentUser(new RepositoryCallback<User>() {
            @Override public void onSuccess(User current) {
                if (!isCurrent(attempt)) return;
                if (current == null || current.getRole() != UserRole.MANAGER || !uid.equals(current.getId())) {
                    showError();
                    return;
                }
                requestIncome(current, attempt, fresh -> {
                    if (bank == null && (!fresh.canWithdraw(expected, amount)
                            || !fresh.incomes().equals(settlement.incomes()))) {
                        failed(attempt);
                        return;
                    }
                    bookings().savePreviewWallet(current, expected, bank == null ? expected.bank() : bank, amount,
                            new RepositoryCallback<Wallet>() {
                                @Override public void onSuccess(Wallet result) {
                                    if (!isCurrent(attempt)) return;
                                    ready();
                                    busy = false;
                                    wallet = result;
                                    settlement = fresh;
                                    history = bank == null;
                                    home();
                                    if (history) complete();
                                }
                                @Override public void onError(String ignored) { failed(attempt); }
                            });
                });
            }
            @Override public void onError(String ignored) { if (isCurrent(attempt)) showError(); }
        });
    }

    private void complete() {
        dialog = FinalActionDialog.show(this, R.string.settlement_preview_completed, R.string.settlement_preview_success,
                R.string.permission_guide_confirm, null, R.drawable.bodeul_final_completion_check);
    }
}
