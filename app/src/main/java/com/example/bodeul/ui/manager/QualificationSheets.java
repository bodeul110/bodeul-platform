package com.example.bodeul.ui.manager;

import android.app.Activity;
import android.graphics.Bitmap;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.core.view.ViewCompat;

import com.example.bodeul.R;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

final class QualificationSheets {
    private QualificationSheets() {}

    static BottomSheetDialog sheet(Activity host, int layout) {
        BottomSheetDialog dialog = new BottomSheetDialog(host, R.style.FinalDocumentSheetTheme);
        dialog.setContentView(layout);
        dialog.getBehavior().setShouldRemoveExpandedCorners(false);
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        return dialog;
    }

    static BottomSheetDialog sources(Activity host, boolean signupDraft, View.OnClickListener pick) {
        BottomSheetDialog dialog = sheet(host, R.layout.sheet_signup_image_source);
        dialog.findViewById(R.id.signupDraftProof).setVisibility(signupDraft ? View.VISIBLE : View.GONE);
        for (int id : new int[]{R.id.signupDraftProof, R.id.signupFiles, R.id.signupGallery, R.id.signupCamera}) {
            dialog.findViewById(id).setOnClickListener(view -> {
                if (!dialog.isShowing()) return;
                dialog.dismiss();
                pick.onClick(view);
            });
        }
        return dialog;
    }

    static BottomSheetDialog preview(Activity host, String label, Bitmap bitmap,
                                     Runnable replace, Runnable save, Runnable cancel) {
        BottomSheetDialog dialog = sheet(host, R.layout.sheet_qualification_preview);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        TextView title = dialog.findViewById(R.id.qualificationPreviewTitle);
        title.setText(label);
        ViewCompat.setAccessibilityHeading(title, true);
        ImageView image = dialog.findViewById(R.id.qualificationPreviewImage);
        image.setImageBitmap(bitmap);
        dialog.findViewById(R.id.qualificationPreviewClose).setOnClickListener(v -> dialog.cancel());
        dialog.setOnCancelListener(d -> cancel.run());
        dialog.findViewById(R.id.qualificationPreviewReplace).setOnClickListener(v -> replace.run());
        dialog.findViewById(R.id.qualificationPreviewSave).setOnClickListener(v -> save.run());
        return dialog;
    }
}
