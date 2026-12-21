package com.example.bodeul.ui.manager;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.LayoutInflater;
import android.view.View;

import com.example.bodeul.R;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

final class ManagerMatchSheet {
    final BottomSheetDialog dialog;
    final View root;

    ManagerMatchSheet(Context context, int layout) {
        dialog = new BottomSheetDialog(context);
        root = LayoutInflater.from(dialog.getContext()).inflate(layout, null, false);
        dialog.setContentView(root);
        root.findViewById(R.id.buttonMatchClose).setOnClickListener(v -> dialog.dismiss());
        View sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (sheet != null) sheet.setBackground(new ColorDrawable(Color.TRANSPARENT));
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
    }
}
