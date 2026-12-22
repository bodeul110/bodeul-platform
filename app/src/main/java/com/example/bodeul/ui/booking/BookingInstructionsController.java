package com.example.bodeul.ui.booking;

import android.text.TextUtils;
import android.view.View;
import android.widget.Toast;
import com.example.bodeul.R;
import com.example.bodeul.data.BookingRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.BookingInstructions;
import com.example.bodeul.domain.model.BookingPaymentStatus;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import java.util.Calendar;
import java.util.Date;

/** 같은 버전의 주기적 조회는 유지하되 배정·계정 변경 뒤에는 이전 편집을 폐기한다. */
final class BookingInstructionsController {
    private final View open, summary;
    private final BookingRepository repository;
    private final Runnable reload;
    private BookingInstructionsSheet sheet;
    private User user;
    private AppointmentRequest request;
    private BookingInstructions shown;
    private boolean editable;

    BookingInstructionsController(View root, BookingRepository repository, Runnable reload) {
        summary = root.findViewById(R.id.bookingInstructionsSummary);
        open = root.findViewById(R.id.buttonOpenInstructions);
        open.setOnClickListener(v -> show());
        this.repository = repository;
        this.reload = reload;
    }

    void bind(User current, AppointmentRequest latest) {
        if (current.getRole() != UserRole.PATIENT) {
            stop();
            return;
        }
        BookingInstructions content = BookingInstructions.from(latest);
        boolean allowed = canEdit(current, latest, System.currentTimeMillis());
        if (sheet != null && (!TextUtils.equals(user.getId(), current.getId()) || user.getRole() != current.getRole()
                || !TextUtils.equals(request.getId(), latest.getId()) || !shown.equals(content) || editable != allowed)) {
            stop();
            message(R.string.instructions_reload);
        }
        user = current;
        request = latest;
        shown = content;
        editable = allowed;
        open.setVisibility(View.VISIBLE);
        summary.setVisibility(View.VISIBLE);
        open.setEnabled(true);
    }

    void stop() {
        if (sheet != null) sheet.dismiss();
        sheet = null;
        user = null;
        request = null;
        shown = null;
        open.setEnabled(false);
        summary.setVisibility(View.GONE);
        open.setVisibility(View.GONE);
    }

    private void show() {
        if (request == null || sheet != null) return;
        editable = editable && canEdit(user, request, System.currentTimeMillis());
        sheet = new BookingInstructionsSheet(open.getContext(), shown, editable, this::save, () -> sheet = null);
        sheet.show();
    }

    private void save(BookingInstructions change) {
        if (sheet == null) return;
        if (!editable || !canEdit(user, request, System.currentTimeMillis()) || change.version() != shown.version()) {
            finish(R.string.instructions_reload);
            return;
        }
        BookingInstructionsSheet active = sheet;
        repository.updateInstructions(user, request.getId(), change, new RepositoryCallback<Void>() {
            @Override public void onSuccess(Void result) {
                if (active == sheet) finish(R.string.instructions_saved);
            }

            @Override public void onError(String message) {
                if (active == sheet) finish(R.string.instructions_check);
            }
        });
    }

    private void finish(int text) {
        stop();
        message(text);
        reload.run();
    }

    private void message(int text) {
        Toast.makeText(open.getContext(), text, Toast.LENGTH_SHORT).show();
    }

    static boolean canEdit(User user, AppointmentRequest request, long now) {
        if (user == null || user.getRole() != UserRole.PATIENT || request.getServerVersion() < 0
                || request.getStatus() != AppointmentStatus.REQUESTED || !TextUtils.isEmpty(request.getManagerUserId())
                || BookingStatusCoordinator.isAwaitingDeposit(request)) return false;
        Calendar visit = BookingAppointmentDateTime.parse(request.getAppointmentAt());
        if (visit == null || visit.getTimeInMillis() <= now) return false;
        BookingPaymentStatus status = BookingPaymentStatus.fromValue(request.getPaymentStatusCode());
        if (!status.isPreview()) return true;
        Date deadline = BankTransferPaymentCoordinator.parseIsoTimestamp(request.getPreviewPaymentUntil());
        return status == BookingPaymentStatus.PREVIEW_MATCHING && deadline != null && deadline.getTime() > now;
    }
}
