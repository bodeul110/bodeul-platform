package com.example.bodeul.ui.manager;

import android.content.Context;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.example.bodeul.R;
import com.example.bodeul.ui.common.DetailViews;
import com.example.bodeul.ui.common.SessionRecordText;
import java.util.ArrayList;
import java.util.List;

/** 인쇄 형식으로 확인된 행과 자유 메모를 구분한다. 예약 당시 복용 약은 원문 그대로 둔다. */
final class MedicationRecordCards {
    private final LinearLayout host;
    private final Context context;

    MedicationRecordCards(LinearLayout host) {
        this.host = host;
        context = host.getContext();
    }

    void previous(String value) {
        if (value != null && !value.trim().isEmpty()) {
            section(R.string.step_records_previous_medication, split(value));
        }
    }

    void confirmed(String notes) {
        if (notes == null || notes.trim().isEmpty()) return;
        List<String> medicines = new ArrayList<>();
        List<String> other = new ArrayList<>();
        for (String line : split(notes)) {
            String verified = PrescriptionLines.confirmed(line);
            if (!verified.isEmpty()) medicines.add(verified);
            else other.add(line);
        }
        section(R.string.guide_prescription_added, medicines);
        if (!other.isEmpty()) {
            String content = android.text.TextUtils.join("\n", other);
            section(R.string.step_records_medication, java.util.Collections.singletonList(content));
        }
    }

    void receipt(String place, long received) {
        List<String> cells = new ArrayList<>();
        if (place != null && !place.trim().isEmpty()) {
            cells.add(context.getString(R.string.guide_prescription_pharmacy) + "\n" + place.trim());
        }
        if (received > 0) {
            cells.add(context.getString(R.string.step_records_received) + "\n" + SessionRecordText.receivedTime(received));
        }
        section(R.string.guide_prescription_receipt, cells);
    }

    private List<String> split(String text) {
        List<String> lines = new ArrayList<>();
        for (String line : text.split("[\\n\\r]+")) {
            if (!line.trim().isEmpty()) lines.add(line.trim());
        }
        // 긴 자유 메모를 수백 개의 카드로 늘리지 않는다.
        return lines.size() > 20 ? java.util.Collections.singletonList(text.trim()) : lines;
    }

    private void section(int title, List<String> items) {
        if (items.isEmpty()) return;
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_final_guide_outline);
        card.setPadding(dp(15), dp(18), dp(15), dp(18));
        host.addView(card, -1, -2);
        DetailViews.text(card, context.getText(title), R.style.FinalGuideSection);
        int columns = context.getResources().getConfiguration().fontScale > 1.25f ||
                context.getResources().getConfiguration().screenWidthDp < 344 ? 1 : 2;
        int index = 0;
        while (index < items.size()) {
            DetailViews.space(card, 12);
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBaselineAligned(false);
            card.addView(row, -1, -2);
            for (int n = 0; n < columns && index < items.size(); n++) {
                String value = items.get(index);
                if (n > 0 && value.length() > 48) break;
                TextView cell = DetailViews.text(row, value, R.style.FinalSettingsValue);
                cell.setSaveEnabled(false);
                cell.setBackgroundResource(R.drawable.bg_final_guide_input);
                cell.setPadding(dp(10), dp(10), dp(10), dp(10));
                var params = new LinearLayout.LayoutParams(0, -2, 1);
                if (n > 0) params.setMarginStart(dp(6));
                cell.setLayoutParams(params);
                index++;
                if (value.length() > 48) break;
            }
        }
        DetailViews.space(host, 20);
    }

    private int dp(int value) { return DetailViews.dp(context, value); }
}
