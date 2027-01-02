package com.example.bodeul.ui.booking;

import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import com.example.bodeul.R;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

/** 선택 창의 모서리와 최대 높이를 맞추고 작은 화면에서는 본문만 스크롤한다. */
abstract class BookingSelectorSheet extends BottomSheetDialogFragment {
    protected abstract int preferredHeightDp();

    @Override public void onStart() {
        super.onStart();
        configure((BottomSheetDialog) requireDialog(), preferredHeightDp());
    }

    static void configure(BottomSheetDialog dialog, int preferredHeight) {
        configure(dialog, preferredHeight, 60);
    }

    static void configure(BottomSheetDialog dialog, int preferredHeight, int topGapDp) {
        android.util.DisplayMetrics metrics = dialog.getContext().getResources().getDisplayMetrics();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        View sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (sheet == null) return;
        sheet.setBackgroundResource(R.drawable.bg_final_department_sheet);
        sheet.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                int radius = Math.round(20 * metrics.density);
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight() + radius, radius);
            }
        });
        sheet.setClipToOutline(true);
        int maxHeight = metrics.heightPixels - Math.round(topGapDp * metrics.density);
        int height = Math.round(preferredHeight * metrics.density * Math.max(1f, dialog.getContext().getResources().getConfiguration().fontScale));
        View wheels = sheet.findViewById(R.id.bookingTimeRoot);
        // 시간 휠은 Material이 나중에 반영하는 하단 시스템 바 여백만큼 내용 높이를 확보한다.
        Runnable resize = () -> {
            int target = Math.min(maxHeight, height + (wheels == null ? 0 : sheet.getPaddingBottom()));
            if (sheet.getLayoutParams().height != target) {
                sheet.getLayoutParams().height = target;
                sheet.requestLayout();
            }
        };
        resize.run();
        if (wheels != null) {
            wheels.setOnApplyWindowInsetsListener((view, insets) -> {
                view.post(resize);
                return insets;
            });
            wheels.requestApplyInsets();
        }
        expand(dialog);
    }

    static void expand(BottomSheetDialog dialog) {
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
    }

    protected int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
