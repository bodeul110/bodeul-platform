package com.example.bodeul.ui.manager;

import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.data.ManagerRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.ManagerMatchOffer;
import com.example.bodeul.domain.model.ManagerMatchOffer.Result;

import java.util.function.Consumer;

/** 화면에서 선택한 버전만 확정하며, 확정 결과와 그 뒤의 상세 조회 실패를 구분한다. */
final class ManagerMatchDetail {
    private final View root;
    private final ManagerRepository repository;
    private final ManagerMatchPlaces places;
    private final Consumer<Boolean> visible;
    private final Consumer<Boolean> refresh;
    private ManagerMatchOffer offer;
    private String uid;
    private boolean submitting;
    private boolean resolved;
    private int generation;
    private ManagerMatchSheet result;
    private final ManagerMatchOverlays overlays;

    ManagerMatchDetail(View root, ManagerRepository repository, ManagerMatchPlaces places, Consumer<Boolean> visible,
            Consumer<Boolean> refresh) {
        this.root = root;
        this.repository = repository;
        this.places = places;
        overlays = new ManagerMatchOverlays(root.getContext(), places);
        this.visible = visible;
        this.refresh = refresh;
        root.findViewById(R.id.buttonMatchBack).setOnClickListener(v -> back());
        root.findViewById(R.id.buttonMatchLocation).setOnClickListener(v -> location());
    }

    void open(String uid, ManagerMatchOffer offer) {
        if (this.offer != null) return;
        this.uid = uid;
        this.offer = offer;
        render(null);
        root.setVisibility(View.VISIBLE);
        visible.accept(true);
    }

    private void render(AppointmentRequest confirmed) {
        ManagerMatchBinder.detail(root, offer, confirmed);
        bindAddress(root);
        ((ScrollView) root.findViewById(R.id.scrollMatchDetail)).scrollTo(0, 0);
        View notes = root.findViewById(R.id.buttonMatchNotes);
        notes.setEnabled(true);
        notes.setOnClickListener(confirmed == null ? null : v -> showNotes(v, confirmed));
        root.findViewById(R.id.buttonMatchSubmit).setOnClickListener(v -> {
            if (confirmed != null) finish(true);
            else submit();
        });
    }

    private void showNotes(View button, AppointmentRequest confirmed) {
        if (!button.isEnabled() || offer == null) return;
        if (!BuildConfig.CARE_DETAILS_PREVIEW) {
            overlays.notes(confirmed);
            return;
        }
        // 확정 직후에도 다른 기기에서 동행을 종료하거나 배정을 취소할 수 있다.
        int attempt = ++generation;
        button.setEnabled(false);
        repository.getAssignedInstructions(uid, confirmed.getId(), new RepositoryCallback<AppointmentRequest>() {
            @Override public void onSuccess(AppointmentRequest current) {
                if (attempt != generation) return;
                if (current == null || !confirmed.getId().equals(current.getId())
                        || current.getStatus() != confirmed.getStatus()) {
                    onError("");
                    return;
                }
                button.setEnabled(true);
                overlays.notes(current);
            }

            @Override public void onError(String ignored) {
                if (attempt != generation) return;
                Toast.makeText(root.getContext(), R.string.instructions_unavailable, Toast.LENGTH_SHORT).show();
                finish(true);
            }
        });
    }

    private void bindAddress(View card) {
        ManagerMatchOffer target = offer;
        places.resolve(target.getHospital(), place -> {
            if (target == offer && place != null && !place.getAddress().isEmpty()) {
                ((TextView) card.findViewById(R.id.textMatchTime)).setText(place.getAddress());
            }
        });
    }

    private void submit() {
        if (offer == null || submitting || resolved) return;
        submitting = true;
        int attempt = ++generation;
        TextView submit = root.findViewById(R.id.buttonMatchSubmit);
        submit.setEnabled(false);
        submit.setText(R.string.match_pending);
        root.findViewById(R.id.buttonMatchLocation).setEnabled(false);
        repository.claimMatch(uid, offer, new RepositoryCallback<Result>() {
            @Override public void onSuccess(Result status) {
                if (attempt != generation || !submitting) return;
                submitting = false;
                resolved = true;
                showResult(status, attempt);
            }
            @Override public void onError(String message) {
                onSuccess(null);
            }
        });
    }

    private void showResult(Result status, int attempt) {
        result = new ManagerMatchSheet(root.getContext(), R.layout.sheet_match_result);
        View sheet = result.root;
        boolean success = status == Result.CONFIRMED;
        boolean pending = status == Result.DEPOSIT_PENDING;
        ImageView icon = sheet.findViewById(R.id.imageMatchResult);
        if (status == null) icon.setVisibility(View.GONE);
        else icon.setImageResource(success || pending ? R.drawable.bodeul_final_match_done : R.drawable.ic_match_failed);
        ((TextView) sheet.findViewById(R.id.textMatchResult)).setText(success ? R.string.match_done
                : pending ? R.string.match_deposit_pending : status == null ? R.string.match_unknown : R.string.match_fail);
        TextView body = sheet.findViewById(R.id.textMatchResultBody);
        body.setText(message(status));
        ManagerMatchBinder.hospital(sheet, offer);
        bindAddress(sheet);
        sheet.findViewById(R.id.buttonMatchLocation).setOnClickListener(v -> location());
        LinearLayout summary = sheet.findViewById(R.id.layoutMatchMeeting);
        if (success) ManagerMatchBinder.note(summary, R.string.match_details_loading);
        else ManagerMatchBinder.meeting(sheet, offer, null, true);
        TextView confirm = sheet.findViewById(R.id.buttonMatchConfirm);
        if (status == null) confirm.setText(R.string.match_show_history);
        confirm.setOnClickListener(v -> finish(status == null));
        result.dialog.setOnDismissListener(dialog -> {
            if (attempt == generation) finish(status == null);
        });
        result.dialog.show();
        if (!success) return;

        repository.getConfirmedMatch(uid, offer, new RepositoryCallback<AppointmentRequest>() {
            @Override public void onSuccess(AppointmentRequest request) {
                if (attempt != generation || result == null) return;
                if (request == null) { onError(""); return; }
                String name = request.getPatientName();
                if (name != null && !name.trim().isEmpty()) {
                    body.setText(root.getContext().getString(R.string.match_success_name, name));
                }
                ((TextView) sheet.findViewById(R.id.textMatchSummaryTitle)).setText(R.string.match_patient);
                ManagerMatchBinder.meeting(sheet, offer, request, true);
                View detail = sheet.findViewById(R.id.buttonMatchResultDetail);
                detail.setVisibility(View.VISIBLE);
                detail.setOnClickListener(v -> {
                    if (result == null || attempt != generation) return;
                    result.dialog.setOnDismissListener(null);
                    result.dialog.dismiss();
                    result = null;
                    if (repository.supportsAssignmentRelease()) {
                        // 직후의 확정 응답을 재사용하지 않고 배정 내역과 같은 화면에서 권한과 세션을 다시 확인한다.
                        clear();
                        var context = root.getContext();
                        context.startActivity(ManagerAssignmentActivity.createIntent(context, request.getId()));
                        return;
                    }
                    root.findViewById(R.id.buttonMatchLocation).setEnabled(true);
                    render(request);
                });
            }

            @Override public void onError(String ignored) {
                if (attempt != generation || result == null) return;
                summary.removeAllViews();
                ManagerMatchBinder.note(summary, R.string.match_details_unavailable);
                confirm.setText(R.string.match_show_history);
                confirm.setOnClickListener(v -> finish(true));
            }
        });
    }

    private int message(Result status) {
        if (status == null) return R.string.match_check_history;
        switch (status) {
            case DEPOSIT_PENDING: return R.string.match_deposit_pending_message;
            case CONFIRMED: return R.string.match_success;
            case TAKEN: return R.string.match_taken;
            case CHANGED: return R.string.match_changed;
            case FORBIDDEN: return R.string.match_approved_only;
            default: return R.string.match_withdrawn;
        }
    }

    private void location() {
        if (offer != null && !submitting) overlays.location(offer.getHospital(), null);
    }

    boolean back() {
        if (offer == null) return false;
        if (!submitting) finish(false);
        return true;
    }

    private void finish(boolean history) {
        boolean changed = resolved;
        clear();
        if (changed) refresh.accept(history);
    }

    void clear() {
        generation++;
        overlays.clear();
        dismiss(result);
        result = null;
        submitting = false;
        resolved = false;
        uid = null;
        if (offer == null) return;
        offer = null;
        root.setVisibility(View.GONE);
        ((TextView) root.findViewById(R.id.textMatchHospital)).setText(null);
        ((TextView) root.findViewById(R.id.textMatchTime)).setText(null);
        ((ImageView) root.findViewById(R.id.imageMatchHospital)).setImageDrawable(null);
        root.findViewById(R.id.buttonMatchLocation).setEnabled(true);
        root.findViewById(R.id.buttonMatchNotes).setOnClickListener(null);
        root.findViewById(R.id.buttonMatchSubmit).setOnClickListener(null);
        ((LinearLayout) root.findViewById(R.id.layoutMatchPatient)).removeAllViews();
        ((LinearLayout) root.findViewById(R.id.layoutMatchMeeting)).removeAllViews();
        visible.accept(false);
    }

    private static void dismiss(ManagerMatchSheet sheet) {
        if (sheet == null) return;
        sheet.dialog.setOnDismissListener(null);
        sheet.dialog.dismiss();
    }
}
