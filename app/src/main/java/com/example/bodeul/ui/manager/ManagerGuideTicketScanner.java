package com.example.bodeul.ui.manager;

import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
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
    private CompanionSession session;
    private ReceptionConfirmation pending;
    private String manager;
    private boolean scanning;
    private boolean writable;
    private ReceptionTicket candidate;
    private AlertDialog review;

    ManagerGuideTicketScanner(ManagerGuideActivity owner, Supplier<String> currentUser,
                              ManagerGuideReceptionInputs inputs) {
        this.owner = owner;
        this.currentUser = currentUser;
        this.inputs = inputs;
        button = owner.findViewById(R.id.buttonGuideScanTicket);
        status = owner.findViewById(R.id.textGuideScanStatus);
        button.setOnClickListener(v -> scan());
    }

    void bind(CompanionSession session, boolean writable) {
        this.session = session;
        this.writable = writable && session != null && ReceptionConfirmation.from(session).matches(session);
        if (pending != null && !pending.matches(session)) clear();
        button.setEnabled(this.writable && pending == null);
        if (!this.writable) dismissReview();
        else if (pending != null) button.post(this::showResult);
    }

    void clear() {
        dismissReview();
        pending = null;
        candidate = null;
        manager = null;
        scanning = false;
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

    private void scan() {
        if (!writable || pending != null || !button.isShown()) return;
        manager = currentUser.get();
        if (manager == null || manager.isEmpty()) return;
        ReceptionConfirmation expected = ReceptionConfirmation.from(session);
        if (!expected.matches(session)) return;
        pending = expected;
        scanning = true;
        button.setEnabled(false);
        status.setVisibility(View.GONE);
        inputs.finishInput();
        try {
            // 스캐너 실행으로 호스트가 일시 중지되므로 Activity에 종속된 완료 콜백은 사용하지 않는다.
            owner.scanReceptionTicket().addOnCompleteListener(task -> {
                if (pending != expected || owner.isDestroyed() || owner.isFinishing()) return;
                scanning = false;
                if (!task.isSuccessful()) {
                    finish(task.isCanceled() ? 0 : R.string.guide_ticket_unavailable);
                    return;
                }
                candidate = ReceptionTicket.parse(task.getResult());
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
        if (candidate == null) {
            finish(R.string.guide_ticket_invalid);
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
        manager = null;
        scanning = false;
        button.setEnabled(writable);
        button.setText(R.string.guide_ticket_rescan);
        if (message != 0) {
            status.setText(message);
            status.setVisibility(View.VISIBLE);
        }
    }
}
