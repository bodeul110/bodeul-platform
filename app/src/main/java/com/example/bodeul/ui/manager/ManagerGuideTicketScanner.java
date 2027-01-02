package com.example.bodeul.ui.manager;

import android.view.View;
import android.widget.TextView;

import android.app.Dialog;
import android.graphics.Bitmap;
import com.example.bodeul.BuildConfig;
import androidx.lifecycle.Lifecycle;

import com.example.bodeul.R;
import com.example.bodeul.data.ManagerRepository.ReceptionConfirmation;
import com.example.bodeul.domain.model.CompanionSession;
import com.google.android.gms.tasks.Task;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions;
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning;

import java.util.function.Supplier;

/** 스캐너 복귀 뒤 인증과 같은 단계의 재조회가 끝나야 후보를 보여 준다. */
final class ManagerGuideTicketScanner {
    private final ManagerGuideActivity owner;
    private final Supplier<String> currentUser;
    private final ManagerGuideReceptionInputs inputs;
    private final TextView button;
    private final TextView status;
    private final TextView photo;
    private Bitmap preview;
    private boolean readingPhoto;
    private CompanionSession session;
    private ReceptionConfirmation pending;
    private String manager;
    private boolean scanning;
    private boolean writable;
    private ReceptionTicket candidate;
    private Dialog review;

    ManagerGuideTicketScanner(ManagerGuideActivity owner, Supplier<String> currentUser,
                              ManagerGuideReceptionInputs inputs) {
        this.owner = owner;
        this.currentUser = currentUser;
        this.inputs = inputs;
        button = owner.findViewById(R.id.buttonGuideScanTicket);
        status = owner.findViewById(R.id.textGuideScanStatus);
        button.setOnClickListener(v -> scan(false, false));
        photo = owner.findViewById(R.id.buttonGuideTicketPhoto);
        if (BuildConfig.INTEGRATED_PREVIEW) {
            photo.setVisibility(View.VISIBLE);
            photo.setOnClickListener(v -> choosePhoto());
        }
    }

    void bind(CompanionSession session, boolean writable) {
        this.session = session;
        this.writable = writable && session != null && ReceptionConfirmation.from(session).matches(session);
        if (pending != null && !pending.matches(session)) clear();
        button.setEnabled(this.writable && pending == null);
        photo.setEnabled(button.isEnabled());
        if (!this.writable) dismissReview();
        else if (pending != null) button.post(this::showResult);
    }

    void clear() {
        dismissReview();
        review = null;
        pending = null;
        candidate = null;
        preview = null;
        manager = null;
        scanning = false;
        readingPhoto = false;
        status.setVisibility(View.GONE);
        button.setText(R.string.guide_ticket_scan);
    }

    void dismissReview() {
        if (review != null) review.dismiss();
    }

    static Task<String> readBarcode(ManagerGuideActivity owner) {
        var options = new GmsBarcodeScannerOptions.Builder().enableAutoZoom().build();
        return GmsBarcodeScanning.getClient(owner, options).startScan()
                .continueWith(task -> task.getResult().getRawValue());
    }

    private void choosePhoto() {
        if (!writable || session == null || pending != null || !photo.isShown() || review != null) return;
        var expected = ReceptionConfirmation.from(session);
        String user = currentUser.get();
        if (user == null || user.isEmpty()) return;
        review = new MaterialAlertDialogBuilder(owner)
                .setTitle(R.string.guide_ticket_photo_title)
                .setMessage(R.string.guide_ticket_photo_info)
                .setNeutralButton(android.R.string.cancel, null)
                .setNegativeButton(R.string.guide_ticket_photo_select, (dialog, which) -> {
                    if (expected.matches(session) && user.equals(currentUser.get())) scan(true, false);
                })
                .setPositiveButton(R.string.guide_ticket_photo_camera, (dialog, which) -> {
                    if (expected.matches(session) && user.equals(currentUser.get())) scan(true, true);
                }).create();
        review.setOnDismissListener(dialog -> {
            if (dialog == review) {
                review = null;
                if (pending != null) button.post(this::showResult);
            }
        });
        review.show();
    }

    private void scan(boolean usePhoto, boolean camera) {
        if (!writable || pending != null || !button.isShown()) return;
        manager = currentUser.get();
        if (manager == null || manager.isEmpty()) return;
        ReceptionConfirmation expected = ReceptionConfirmation.from(session);
        if (!expected.matches(session)) return;
        pending = expected;
        scanning = true;
        readingPhoto = usePhoto;
        button.setEnabled(false);
        photo.setEnabled(false);
        status.setVisibility(usePhoto ? View.VISIBLE : View.GONE);
        if (usePhoto) status.setText(R.string.guide_photo_reading);
        inputs.finishInput();
        try {
            // 스캐너 실행으로 호스트가 일시 중지되므로 Activity에 종속된 완료 콜백은 사용하지 않는다.
            if (usePhoto) {
                owner.readTicketPhoto(camera).addOnCompleteListener(task -> {
                    Bitmap image = task.isSuccessful() ? task.getResult() : null;
                    if (pending != expected || owner.isFinishing() || owner.isDestroyed()) {
                        if (image != null) image.recycle();
                        return;
                    }
                    scanning = false;
                    preview = image;
                    showResult();
                });
                return;
            }
            Task<ReceptionTicket> scan = owner.scanReceptionTicket()
                    .continueWith(result -> ReceptionTicket.parse(result.getResult()));
            scan.addOnCompleteListener(task -> {
                if (pending != expected || owner.isDestroyed() || owner.isFinishing()) return;
                scanning = false;
                if (!task.isSuccessful()) {
                    finish(task.isCanceled() ? 0 : R.string.guide_ticket_unavailable);
                    return;
                }
                candidate = task.getResult();
                showResult();
            });
        } catch (RuntimeException unavailable) {
            finish(R.string.guide_ticket_unavailable);
        }
    }

    private boolean valid() {
        return pending != null && pending.matches(session) && manager.equals(currentUser.get())
                && writable && button.isShown() && !owner.isFinishing() && !owner.isDestroyed();
    }

    void showResult() {
        if (pending == null || scanning || review != null || !writable
                || !owner.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) return;
        if (!valid()) {
            finish(0);
            return;
        }
        if (readingPhoto && preview != null) {
            var ticket = pending;
            review = TicketPhotoReview.create(owner, preview, result -> {
                if (pending != ticket || !valid()) return;
                inputs.applyScan(result);
                status.setText(R.string.guide_ticket_picture_applied);
                status.setVisibility(View.VISIBLE);
            });
            review.setOnDismissListener(dialog -> {
                if (review != dialog) return;
                review = null;
                if (ticket == pending) finish(0);
            });
            review.show();
            review.getWindow().setLayout(-1, -1);
            return;
        }
        if (candidate == null) {
            finish(readingPhoto ? R.string.guide_photo_failed : R.string.guide_ticket_invalid);
            return;
        }
        var ticket = candidate;
        String wait = ticket.minutes().isEmpty() ? owner.getString(R.string.guide_ticket_manual)
                : ticket.minutes() + owner.getString(R.string.guide_reception_minutes_unit);
        review = new MaterialAlertDialogBuilder(owner)
                .setTitle(R.string.guide_reception_hero_title)
                .setMessage(owner.getString(R.string.guide_ticket_preview, ticket.queue(), wait))
                .setNegativeButton(R.string.guide_reception_cancel, null)
                .setPositiveButton(R.string.guide_reception_apply, (dialog, which) -> {
                    if (!valid() || ticket != candidate) return;
                    inputs.applyScan(ticket);
                    status.setText(ticket.minutes().isEmpty()
                            ? R.string.guide_ticket_missing_time : R.string.guide_ticket_review);
                    status.setVisibility(View.VISIBLE);
                }).create();
        review.setOnDismissListener(dialog -> {
            if (dialog != review) return;
            review = null;
            finish(0);
        });
        review.show();
    }

    private void finish(int message) {
        pending = null;
        candidate = null;
        preview = null;
        manager = null;
        scanning = false;
        button.setEnabled(writable);
        photo.setEnabled(writable);
        if (!readingPhoto) button.setText(R.string.guide_ticket_rescan);
        else if (owner.getText(R.string.guide_photo_reading).equals(status.getText())) status.setVisibility(View.GONE);
        readingPhoto = false;
        if (message != 0) {
            status.setText(message);
            status.setVisibility(View.VISIBLE);
        }
    }
}
