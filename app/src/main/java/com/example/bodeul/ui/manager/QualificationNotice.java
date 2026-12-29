package com.example.bodeul.ui.manager;

import android.app.Activity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.view.ViewCompat;

import com.example.bodeul.R;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

/** 실제 제출과 가입 검수의 마지막 안내를 구분한다. 확인 전에는 선택 권한을 요청하지 않는다. */
public final class QualificationNotice {
    private QualificationNotice() {}

    public static BottomSheetDialog show(Activity host, boolean preview, Runnable proceed) {
        BottomSheetDialog dialog = new BottomSheetDialog(host, R.style.FinalDocumentSheetTheme);
        dialog.setContentView(R.layout.sheet_qualification_notice);
        dialog.getBehavior().setShouldRemoveExpandedCorners(false);
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        ViewCompat.setAccessibilityHeading(dialog.findViewById(R.id.qualificationNoticeTitle), true);
        LinearLayout items = dialog.findViewById(R.id.qualificationNoticeItems);
        int[] labels = { R.string.qualification_notice_mask, R.string.qualification_notice_whole,
                preview ? R.string.qualification_notice_demo : R.string.qualification_notice_scope };
        float density = host.getResources().getDisplayMetrics().density;
        for (int i = 0; i < labels.length; i++) {
            View row = host.getLayoutInflater().inflate(R.layout.item_qualification_notice, items, false);
            if (i != 0) row.setPadding(0, Math.round(10 * density), 0, 0);
            TextView number = row.findViewById(R.id.qualificationNoticeNumber);
            int size = Math.max(number.getLayoutParams().width, number.getLineHeight());
            number.getLayoutParams().width = number.getLayoutParams().height = size;
            number.setText(String.valueOf(i + 1));
            ((TextView) row.findViewById(R.id.qualificationNoticeText)).setText(labels[i]);
            items.addView(row);
        }
        dialog.findViewById(R.id.qualificationNoticeClose).setOnClickListener(v -> dialog.cancel());
        dialog.findViewById(R.id.qualificationNoticeConfirm).setOnClickListener(v -> {
            v.setEnabled(false);
            dialog.dismiss();
            proceed.run();
        });
        dialog.show();
        return dialog;
    }
}
