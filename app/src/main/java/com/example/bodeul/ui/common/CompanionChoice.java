package com.example.bodeul.ui.common;

import android.view.View;
import android.widget.TextView;

import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;

import com.example.bodeul.R;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/** 화면을 떠나거나 목록에서 기록을 지울 때 쓰는 완성본의 두 버튼 확인 창. */
public final class CompanionChoice {
    private CompanionChoice() {}

    public static AlertDialog show(AppCompatActivity host, @StringRes int title, @StringRes int message,
                                   @StringRes int confirm, Runnable action) {
        View body = DialogContent.inflate(host.getLayoutInflater(), R.layout.dialog_companion_choice);
        TextView heading = body.findViewById(R.id.choiceTitle);
        heading.setText(title);
        ViewCompat.setAccessibilityHeading(heading, true);
        ((TextView) body.findViewById(R.id.choiceDetail)).setText(message);
        TextView yes = body.findViewById(R.id.choiceConfirm);
        yes.setText(confirm);
        AlertDialog dialog = new MaterialAlertDialogBuilder(host).setView(body).create();
        body.findViewById(R.id.choiceCancel).setOnClickListener(v -> dialog.dismiss());
        yes.setOnClickListener(v -> {
            if (!dialog.isShowing() || host.isFinishing() || host.isDestroyed()) return;
            dialog.dismiss();
            action.run();
        });
        dialog.show();
        return dialog;
    }
}
