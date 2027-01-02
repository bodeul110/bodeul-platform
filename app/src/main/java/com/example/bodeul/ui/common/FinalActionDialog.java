package com.example.bodeul.ui.common;

import android.app.Activity;
import android.view.View;
import android.view.Window;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import com.example.bodeul.R;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/** 완성본의 확인 전용·취소/확인 팝업. 취소와 뒤로 가기는 어떤 변경도 실행하지 않는다. */
public final class FinalActionDialog {
    private FinalActionDialog() {}

    public static AlertDialog show(Activity activity, @StringRes int title, @StringRes int message,
                                   @StringRes int positive, @Nullable Runnable onConfirm) {
        return show(activity, title, message, positive, onConfirm, 0);
    }

    public static AlertDialog show(Activity activity, @StringRes int title, @StringRes int message,
                                   @StringRes int positive, @Nullable Runnable onConfirm, @DrawableRes int icon) {
        View view = DialogContent.inflate(activity.getLayoutInflater(), R.layout.dialog_final_action);
        ((TextView) view.findViewById(R.id.finalActionTitle)).setText(title);
        ((TextView) view.findViewById(R.id.finalActionPrompt)).setText(message);
        if (icon != 0) {
            ImageView image = view.findViewById(R.id.finalActionIcon);
            image.setImageResource(icon);
            image.setVisibility(View.VISIBLE);
        }
        AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
                .setBackgroundInsetStart(0).setBackgroundInsetEnd(0).setView(view).create();
        View cancel = view.findViewById(R.id.finalActionCancel);
        cancel.setVisibility(onConfirm == null ? View.GONE : View.VISIBLE);
        cancel.setOnClickListener(v -> dialog.dismiss());
        TextView accept = view.findViewById(R.id.finalActionAccept);
        accept.setText(positive);
        accept.setOnClickListener(v -> {
            if (!dialog.isShowing()) return;
            dialog.dismiss();
            if (onConfirm != null) onConfirm.run();
        });
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            int width = activity.getWindow().getDecorView().getWidth();
            int available = width - 2 * DetailViews.dp(activity, 15);
            if (available > 0) window.setLayout(Math.min(available, DetailViews.dp(activity, 314)), -2);
        }
        return dialog;
    }
}
