package com.example.bodeul.ui.auth;

import android.content.ActivityNotFoundException;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.net.Uri;
import android.view.View;
import android.widget.ImageView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.example.bodeul.R;
import com.example.bodeul.data.QualificationSamples.Kind;
import com.example.bodeul.ui.auth.SignupViewModel.Step;
import com.example.bodeul.ui.manager.QualificationNotice;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;

final class SignupImages {
    private final AppCompatActivity host;
    private final SignupViewModel model;
    private final ImageView portrait;
    private final ImageView proof;
    private final MaterialButton upload;
    private final View card;
    private final SignupDocumentCards documents;
    private final android.widget.CompoundButton keep;
    private final ActivityResultLauncher<PickVisualMediaRequest> gallery;
    private final ActivityResultLauncher<String[]> files;
    private final ActivityResultLauncher<Void> camera;
    private BottomSheetDialog dialog;

    SignupImages(AppCompatActivity host, SignupViewModel model) {
        this.host = host;
        this.model = model;
        portrait = host.findViewById(R.id.signupPortrait);
        proof = host.findViewById(R.id.signupProof);
        upload = host.findViewById(R.id.signupProofPicker);
        card = host.findViewById(R.id.signupQualification);
        documents = new SignupDocumentCards(host, kind -> sources(Step.QUALIFICATION, kind), model::removeSample);
        keep = host.findViewById(R.id.signupKeepDrafts);
        if (com.example.bodeul.BuildConfig.INTEGRATED_PREVIEW) {
            keep.setVisibility(View.VISIBLE);
            keep.setOnCheckedChangeListener((v, checked) -> model.keepSignupDrafts = checked);
        }
        portrait.setClipToOutline(true);
        proof.setClipToOutline(true);
        gallery = host.registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), this::picked);
        files = host.registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::picked);
        // 검수용 촬영은 사진 앱이 돌려주는 미리보기만 받는다.
        camera = host.registerForActivityResult(new ActivityResultContracts.TakePicturePreview(),
                result -> model.picked(null, result));
        portrait.setOnClickListener(v -> sources(Step.PORTRAIT, null));
        upload.setOnClickListener(v -> {
            if (dialog != null) return;
            dialog = QualificationNotice.show(host, true, () -> sources(Step.QUALIFICATION, null));
            dialog.setOnDismissListener(d -> { if (dialog == d) dialog = null; });
        });
    }

    private void picked(Uri uri) { model.picked(uri, null); }

    void bind(Step page) {
        boolean photo = page == Step.PORTRAIT;
        boolean document = page == Step.QUALIFICATION;
        portrait.setVisibility(photo ? View.VISIBLE : View.GONE);
        card.setVisibility(document ? View.VISIBLE : View.GONE);
        portrait.setEnabled(!model.busy());
        upload.setEnabled(!model.busy());
        documents.bind(model, document);
        keep.setEnabled(!model.busy());
        keep.setChecked(model.keepSignupDrafts);
        Bitmap image = model.preview(page);
        if (!photo) portrait.setImageDrawable(null);
        if (!document) proof.setImageDrawable(null);
        if (photo) {
            portrait.setScaleType(image == null ? ImageView.ScaleType.CENTER : ImageView.ScaleType.CENTER_CROP);
            if (image == null) portrait.setImageResource(R.drawable.signup_add_photo);
            else portrait.setImageBitmap(image);
            portrait.setContentDescription(host.getString(image == null
                    ? R.string.manager_signup_photo_add : R.string.manager_signup_photo_change));
        } else if (document) {
            proof.setImageBitmap(image);
            upload.setText(image == null ? R.string.final_documents_upload : R.string.final_documents_replace);
            upload.setTextColor(host.getColor(image == null ? R.color.final_text_secondary : R.color.final_surface));
            upload.setBackgroundTintList(ColorStateList.valueOf(image == null
                    ? host.getColor(R.color.final_input_surface) : host.getColor(R.color.signup_image_overlay)));
        }
    }

    private void sources(Step page, Kind kind) {
        if (model.step.getValue() != page || model.busy() || host.isFinishing()) return;
        BottomSheetDialog sheet = new BottomSheetDialog(host, R.style.FinalDocumentSheetTheme);
        dialog = sheet;
        sheet.setContentView(R.layout.sheet_signup_image_source);
        sheet.getBehavior().setShouldRemoveExpandedCorners(false);
        sheet.getBehavior().setSkipCollapsed(true);
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        sheet.findViewById(R.id.signupFiles).setVisibility(page == Step.QUALIFICATION ? View.VISIBLE : View.GONE);
        View.OnClickListener select = v -> {
            if (dialog != sheet || !sheet.isShowing()) return;
            sheet.dismiss();
            if (!model.beginPick(page, kind)) return;
            try {
                if (v.getId() == R.id.signupFiles) {
                    files.launch(new String[]{"image/jpeg", "image/png", "image/webp"});
                } else if (v.getId() == R.id.signupCamera) {
                    camera.launch(null);
                } else {
                    gallery.launch(new PickVisualMediaRequest.Builder()
                            .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE).build());
                }
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                model.pickFailed();
            }
        };
        sheet.findViewById(R.id.signupFiles).setOnClickListener(select);
        sheet.findViewById(R.id.signupCamera).setOnClickListener(select);
        sheet.findViewById(R.id.signupGallery).setOnClickListener(select);
        sheet.setOnDismissListener(d -> { if (dialog == d) dialog = null; });
        sheet.show();
    }

    void dismiss() {
        if (dialog != null) dialog.dismiss();
    }
}
