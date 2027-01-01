package com.example.bodeul.ui.booking;

import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.example.bodeul.R;
import com.example.bodeul.data.BookingRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.AppointmentFollowUpRecord;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentReviewStars;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;

/** 상세와 이용 내역의 별점 진입을 한곳에서 관리한다. 조회 실패를 미작성으로 취급하지 않는다. */
final class BookingReviewController {
    private static final String DRAFT = "reviewDraft";
    private final View summary;
    private final TextView heading;
    private final TextView scores;
    private final TextView action;
    private final BookingRepository repository;
    private final Runnable reload;
    private final Runnable managerProfile;
    private BookingReviewSheet sheet;
    private User patient;
    private AppointmentFollowUpRecord record;
    private String name;
    private String contact;
    private Bundle pending;
    private boolean openWhenReady;

    BookingReviewController(View root, BookingRepository repository, Runnable reload, Runnable managerProfile,
                            boolean fromHistory, @Nullable Bundle saved) {
        summary = root.findViewById(R.id.bookingReviewSummary);
        heading = root.findViewById(R.id.textReviewSummary);
        scores = root.findViewById(R.id.textReviewScores);
        action = root.findViewById(R.id.buttonBookingReview);
        this.repository = repository;
        this.reload = reload;
        this.managerProfile = managerProfile;
        openWhenReady = saved == null && fromHistory;
        pending = saved == null ? null : saved.getBundle(DRAFT);
        action.setOnClickListener(v -> {
            if (record == null) {
                openWhenReady = true;
                reload.run();
            } else {
                open(null);
            }
        });
    }

    void bind(User user, AppointmentRequest request, BookingStatusScreenModel model,
              @Nullable AppointmentFollowUpRecord result) {
        if (user.getRole() != UserRole.PATIENT || request.getStatus() != AppointmentStatus.COMPLETED) {
            dismiss();
            pending = null;
            patient = null;
            record = null;
            openWhenReady = false;
            summary.setVisibility(View.GONE);
            return;
        }
        if (result != null && !request.getId().equals(result.getRequestId())) result = null;
        // 저장 직전에 시작한 관찰 응답이 늦게 도착해도 새 점수를 되돌리지 않는다.
        if (patient != null && patient.getId().equals(user.getId()) && record != null && result != null
                && record.getRequestId().equals(result.getRequestId()) && record.getVersion() > result.getVersion()) {
            result = record;
        }
        if (sheet != null && (result == null || !patient.getId().equals(user.getId())
                || !record.getRequestId().equals(result.getRequestId()) || record.getVersion() != result.getVersion())) {
            dismiss();
        }
        patient = user;
        record = result;
        name = model.getManagerName().isEmpty()
                ? summary.getContext().getString(R.string.booking_status_line_manager) : model.getManagerName();
        contact = model.getManagerContact();
        render();
        Bundle draft = pending;
        pending = null;
        boolean resume = record != null && draft != null && patient.getId().equals(draft.getString("owner"))
                && record.getRequestId().equals(draft.getString("request"))
                && record.getVersion() == draft.getLong("version", -1);
        if (record != null && (openWhenReady || resume)) open(resume ? draft.getIntArray("scores") : null);
        openWhenReady = false;
    }

    private void render() {
        summary.setVisibility(View.VISIBLE);
        heading.setText(summary.getContext().getString(R.string.final_review_heading, name));
        if (record == null) {
            action.setText(R.string.final_review_reload);
            scores.setText(R.string.final_review_failed);
            return;
        }
        AppointmentReviewStars stars = record.getReviewStars();
        action.setText(stars == null ? R.string.final_history_review_action : R.string.final_review_done);
        scores.setText(stars == null ? summary.getContext().getString(R.string.final_review_body)
                : summary.getContext().getString(R.string.final_review_summary,
                        stars.kindness(), stars.professionalism(), stars.communication()));
    }

    private void open(@Nullable int[] draft) {
        if (sheet != null || patient == null || record == null) return;
        AppointmentReviewStars stars = record.getReviewStars();
        int[] initial = stars == null ? new int[3]
                : new int[]{stars.kindness(), stars.professionalism(), stars.communication()};
        long version = record.getVersion();
        String requestId = record.getRequestId();
        sheet = new BookingReviewSheet(summary.getContext(), name, contact,
                repository.isManagerProfileEnabled() ? managerProfile : null,
                draft == null ? initial : draft, new BookingReviewSheet.Listener() {
            @Override public void save(AppointmentReviewStars choice) {
                BookingReviewSheet active = sheet;
                if (active == null) return;
                repository.saveAppointmentReviewStars(patient, requestId, version, choice,
                        new RepositoryCallback<AppointmentFollowUpRecord>() {
                            @Override public void onSuccess(AppointmentFollowUpRecord saved) {
                                if (sheet != active) return;
                                if (!requestId.equals(saved.getRequestId()) || !choice.equals(saved.getReviewStars())
                                        || saved.getVersion() != version + 1) {
                                    active.showFailure();
                                    return;
                                }
                                record = saved;
                                dismiss();
                                render();
                                Toast.makeText(summary.getContext(), R.string.final_review_saved,
                                        Toast.LENGTH_SHORT).show();
                            }

                            @Override public void onError(String message) {
                                if (sheet == active) active.showFailure();
                            }
                        });
            }

            @Override public void reload() {
                dismiss();
                openWhenReady = true;
                reload.run();
            }

            @Override public void closed() {
                sheet = null;
            }
        });
        sheet.show();
    }

    @Nullable private Bundle currentDraft() {
        if (sheet == null) return pending;
        int[] selected = sheet.draft();
        if (selected == null) return null;
        Bundle draft = new Bundle();
        draft.putString("owner", patient.getId());
        draft.putString("request", record.getRequestId());
        draft.putLong("version", record.getVersion());
        draft.putIntArray("scores", selected);
        return draft;
    }

    void saveState(Bundle saved) {
        saved.putBundle(DRAFT, currentDraft());
    }

    void stop() {
        pending = currentDraft();
        dismiss();
    }

    private void dismiss() {
        if (sheet != null) sheet.dismiss();
        sheet = null;
    }
}
