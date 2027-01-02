package com.example.bodeul.ui.profile;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.PreviewSettlement;
import com.example.bodeul.domain.model.PreviewSettlement.Income;
import com.example.bodeul.domain.model.PreviewSettlement.Wallet;
import com.example.bodeul.domain.model.PreviewSettlement.Withdrawal;
import com.example.bodeul.ui.common.DetailViews;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.TreeMap;
import java.util.function.Consumer;

import static com.example.bodeul.ui.common.DetailViews.dp;

final class SettlementHistoryView {
    private final Context context;
    private final LinearLayout root;
    private final TreeMap<String, List<Income>> months = new TreeMap<>();
    private final Wallet wallet;
    private final Wallet legacy;

    SettlementHistoryView(LinearLayout root, PreviewSettlement settlement, Wallet wallet, Wallet legacy) {
        this.root = root;
        this.context = root.getContext();
        this.wallet = wallet;
        this.legacy = legacy;
        for (Income item : settlement.incomes()) {
            String month = item.meeting().substring(0, 7);
            months.computeIfAbsent(month, k -> new ArrayList<>()).add(item);
        }
    }

    void bind(boolean showHistory, Consumer<Boolean> selected) {
        DetailViews.space(root, 26);
        DetailViews.text(root, context.getString(R.string.settlement_preview_chart), R.style.FinalHomeTitle).setTextSize(16);
        DetailViews.space(root, 10);
        if (months.isEmpty()) {
            caption(root, context.getString(R.string.settlement_preview_empty)).setGravity(Gravity.CENTER);
        } else {
            graph();
        }
        DetailViews.space(root, 26);
        DetailViews.line(root);
        LinearLayout tabs = DetailViews.column(root, false);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout list = DetailViews.column(root, false);
        TextView earnings = tab(tabs, R.string.settlement_preview_income);
        TextView withdrawals = tab(tabs, R.string.settlement_preview_history);
        Consumer<Boolean> switchTab = history -> {
            selected.accept(history);
            highlight(earnings, !history);
            highlight(withdrawals, history);
            list.removeAllViews();
            DetailViews.line(list);
            if (history) withdrawals(list);
            else earnings(list);
        };
        earnings.setOnClickListener(v -> switchTab.accept(false));
        withdrawals.setOnClickListener(v -> switchTab.accept(true));
        switchTab.accept(showHistory);
    }

    private void graph() {
        caption(root, context.getString(R.string.settlement_preview_unit));
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setFillViewport(true);
        LinearLayout bars = new LinearLayout(context);
        bars.setGravity(Gravity.BOTTOM);
        scroll.addView(bars);
        root.addView(scroll, -1, -2);
        long peak = 0;
        for (List<Income> items : months.values()) peak = Math.max(peak, total(items));
        DecimalFormat units = new DecimalFormat("0.####", DecimalFormatSymbols.getInstance(Locale.KOREA));
        String last = months.lastKey();
        int latest = Integer.parseInt(last.substring(0, 4)) * 12 + Integer.parseInt(last.substring(5)) - 1;
        // 최근 5개월과 더 오래된 동행이 있는 달을 모두 표시한다.
        for (int i = latest - 4; i <= latest; i++) {
            String month = String.format(Locale.ROOT, "%04d-%02d", i / 12, i % 12 + 1);
            months.putIfAbsent(month, Collections.emptyList());
        }
        for (Map.Entry<String, List<Income>> month : months.entrySet()) {
            long value = total(month.getValue());
            LinearLayout column = DetailViews.column(bars, true);
            column.setLayoutParams(new LinearLayout.LayoutParams(-2, -2, 1));
            column.setPadding(dp(context, 6), 0, dp(context, 6), dp(context, 6));
            String label = monthName(month.getKey());
            column.setContentDescription(label + " " + amount(value));
            column.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            caption(column, units.format(value / 10000.0)).setGravity(Gravity.CENTER);
            DetailViews.space(column, 4);
            View bar = new View(context);
            GradientDrawable fill = new GradientDrawable();
            fill.setColor(context.getColor(R.color.final_brand_primary));
            float corner = dp(context, 6);
            fill.setCornerRadii(new float[]{corner, corner, corner, corner, 0, 0, 0, 0});
            bar.setBackground(fill);
            column.addView(bar, dp(context, 18), value == 0 ? 0 : Math.max(1, (int) (dp(context, 112) * value / peak)));
            DetailViews.space(column, 6);
            TextView name = caption(column, label.substring(2));
            name.setGravity(Gravity.CENTER);
            name.setTextSize(11);
        }
        scroll.post(() -> scroll.fullScroll(View.FOCUS_RIGHT));
    }

    private void earnings(LinearLayout list) {
        if (months.isEmpty()) return;
        for (String month : months.descendingKeySet()) {
            List<Income> items = months.get(month);
            if (items.isEmpty()) continue;
            DetailViews.space(list, 20);
            pair(list, context.getString(R.string.settlement_preview_count, monthName(month), items.size()),
                    amount(total(items)), true);
            DetailViews.space(list, 8);
            View divider = new View(context);
            divider.setBackgroundColor(context.getColor(R.color.final_brand_primary));
            list.addView(divider, -1, dp(context, 1));
            for (Income item : items) {
                int label = item.card() ? R.string.settlement_preview_card : R.string.settlement_preview_transfer;
                row(list, label, context.getString(R.string.settlement_preview_meeting, item.meeting()), item.amount());
            }
        }
    }

    private record Event(long at, int title, Withdrawal item) {}

    private void withdrawals(LinearLayout list) {
        DetailViews.space(list, 16);
        if (wallet.history().isEmpty()) {
            caption(list, context.getString(R.string.settlement_preview_no_withdrawals)).setGravity(Gravity.CENTER);
        }
        List<Event> events = new ArrayList<>();
        for (Withdrawal item : wallet.history()) {
            if (item.confirmedAt() != 0) {
                events.add(new Event(item.confirmedAt(), R.string.settlement_preview_done, item));
            }
            events.add(new Event(item.time(), item.confirmedAt() == 0
                    ? R.string.settlement_preview_pending : R.string.settlement_preview_request, item));
        }
        showEvents(list, events);
        if (legacy == null) {
            caption(list, context.getString(R.string.settlement_preview_legacy_error));
        } else if (!legacy.history().isEmpty()) {
            DetailViews.space(list, 24);
            caption(list, context.getString(R.string.settlement_preview_legacy));
            events.clear();
            for (Withdrawal item : legacy.history()) {
                events.add(new Event(item.time(), R.string.settlement_preview_legacy_entry, item));
            }
            showEvents(list, events);
        }
    }

    // 신청과 확인은 다른 달일 수 있지만 잔액에서는 한 건만 차감한다.
    private void showEvents(LinearLayout list, List<Event> events) {
        events.sort((a, b) -> Long.compare(b.at(), a.at()));
        SimpleDateFormat date = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA);
        date.setTimeZone(TimeZone.getTimeZone("Asia/Seoul"));
        String[] banks = context.getResources().getStringArray(R.array.settlement_preview_banks);
        String last = "";
        for (Event event : events) {
            String time = date.format(new Date(event.at()));
            String month = time.substring(0, 7);
            if (!month.equals(last)) {
                caption(list, monthName(month));
                DetailViews.line(list);
                last = month;
            }
            String detail = time + " · " + banks[event.item().bank().ordinal()];
            row(list, event.title(), detail, event.item().amount());
        }
    }

    private void row(LinearLayout list, int title, String detail, long value) {
        DetailViews.space(list, 16);
        pair(list, context.getString(title), amount(value), false);
        DetailViews.space(list, 3);
        caption(list, detail);
        DetailViews.space(list, 16);
        DetailViews.line(list);
    }

    private String monthName(String key) {
        return context.getString(R.string.settlement_preview_month, key.substring(0, 4), key.substring(5));
    }

    private String amount(long value) { return context.getString(R.string.settlement_preview_won, value); }

    private static long total(List<Income> items) {
        long total = 0;
        for (Income item : items) total += item.amount();
        return total;
    }

    private void pair(LinearLayout parent, String title, String value, boolean small) {
        LinearLayout line = DetailViews.column(parent, false);
        TextView name = DetailViews.text(line, title, small ? R.style.FinalSettingsValue : R.style.FinalHomeTitle);
        TextView amount = DetailViews.text(line, value, R.style.FinalProfileBody);
        name.setTextSize(small ? 13 : 15);
        amount.setTextSize(small ? 13 : 15);
        if (small) DetailViews.muted(name);
        amount.setTextColor(context.getColor(R.color.final_text_accent_accessible));
        PaymentHistoryView.arrange(line, name, amount, 0);
    }

    private TextView tab(LinearLayout tabs, int id) {
        TextView tab = DetailViews.text(tabs, context.getString(id), R.style.FinalHomeTitle);
        tab.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        tab.setTextSize(16);
        tab.setMinHeight(dp(context, 48));
        tab.setGravity(Gravity.CENTER);
        tab.setFocusable(true);
        return tab;
    }

    private void highlight(TextView tab, boolean selected) {
        tab.setSelected(selected);
        tab.setPaintFlags(selected ? tab.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG
                : tab.getPaintFlags() & ~android.graphics.Paint.UNDERLINE_TEXT_FLAG);
        tab.setTextColor(context.getColor(selected ? R.color.final_text_primary : R.color.final_text_secondary));
    }

    static TextView caption(LinearLayout parent, String value) {
        TextView text = DetailViews.text(parent, value, R.style.FinalSettingsValue);
        text.setTextSize(13);
        DetailViews.muted(text);
        return text;
    }
}
