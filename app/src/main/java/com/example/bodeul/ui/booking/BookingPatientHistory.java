package com.example.bodeul.ui.booking;

import androidx.annotation.Nullable;

import com.example.bodeul.data.AuthRepository;
import com.example.bodeul.data.BookingRepository;
import com.example.bodeul.data.GuardianBookingDraftRepository;
import com.example.bodeul.data.GuardianBookingDraftRepository.ApprovalStatus;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.BookingPaymentStatus;
import com.example.bodeul.domain.model.GuardianBookingStoredDraft.Summary;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** 목록에는 표시할 항목만 남긴다. 선택할 때 같은 원문과 권한을 다시 읽어 적용한다. */
final class BookingPatientHistory {
    interface Source {
        void load(@Nullable Entry selected, BooleanSupplier open, RepositoryCallback<List<Entry>> result);
    }

    record Entry(String sourceId, String name, String maskedPhone, String sex, int age, int height, int weight,
                 UUID patientCode, UUID grantId, long version, String selectedPhone) {
        @Override public String toString() { return "환자 정보[비공개]"; }
    }

    private final BooleanSupplier active;
    private final RepositoryCallback<List<Entry>> result;
    private final Entry selected;
    private final List<Entry> entries = new ArrayList<>();
    private final HashSet<UUID> included = new HashSet<>();

    private BookingPatientHistory(Entry selected, BooleanSupplier active, RepositoryCallback<List<Entry>> result) {
        this.selected = selected;
        this.active = active;
        this.result = result;
    }

    static Source self(AuthRepository auth, BookingRepository repository, String uid) {
        return (selected, open, result) -> {
            var history = new BookingPatientHistory(selected, open, result);
            auth.getCurrentUser(history.callback(user -> {
                if (user.getRole() != UserRole.PATIENT || uid == null || uid.isEmpty() || !uid.equals(user.getId())) {
                    history.fail();
                    return;
                }
                repository.getMyAppointmentRequests(user, history.callback(rows ->
                        history.findSelf(repository, user, rows, 0)));
            }));
        };
    }

    private static boolean eligible(AppointmentRequest request) {
        return request != null && request.getId() != null && !request.getId().isEmpty()
                && request.getPatientUserId() != null && !request.getPatientUserId().isEmpty()
                && request.getStatus() != AppointmentStatus.CANCELED
                && BookingPaymentStatus.fromValue(request.getPaymentStatusCode()).isPreview();
    }

    // 한 환자에게 여러 예약이 있으면 서버의 진료일 내림차순에서 유효한 첫 건만 표시한다.
    private void findSelf(BookingRepository repository, User patient, List<AppointmentRequest> rows, int index) {
        for (int i = index; i < rows.size(); i++) {
            var row = rows.get(i);
            if (!eligible(row) || (selected != null && !row.getId().equals(selected.sourceId()))) continue;
            int next = i + 1;
            repository.getOwnCareSource(patient, row.getId(), callback(detail -> {
                if (!eligible(detail) || !row.getId().equals(detail.getId())
                        || !row.getPatientUserId().equals(detail.getPatientUserId())) {
                    fail();
                    return;
                }
                var care = detail.getCareDetails();
                if (care == null) {
                    findSelf(repository, patient, rows, next);
                    return;
                }
                if (!care.valid()) { fail(); return; }
                Entry entry = new Entry(row.getId(), patient.getName(), mask(patient.getPhone()),
                        care.sex(), care.age(), care.heightCm(), care.weightKg(), null, null, 0, "");
                if (selected != null && !entry.equals(selected)) { fail(); return; }
                result.onSuccess(List.of(entry));
            }));
            return;
        }
        finish();
    }

    static Source guardian(GuardianBookingDraftRepository repository, UUID guardianId, Clock clock,
                           BooleanSupplier sameGuardian) {
        return (selected, open, result) -> {
            var history = new BookingPatientHistory(selected, () -> open.getAsBoolean() && sameGuardian.getAsBoolean(), result);
            if (!history.active.getAsBoolean()) return;
            repository.listDrafts(history.callback(rows -> {
                if (rows.size() > 50 || rows.stream().anyMatch(row -> row == null ||
                        !guardianId.equals(row.getReference().getGuardianId())
                        || guardianId.equals(row.getReference().getPatientId()))) {
                    history.fail();
                    return;
                }
                history.findApproved(repository, rows, 0, clock);
            }));
        };
    }

    private void findApproved(GuardianBookingDraftRepository repository, List<Summary> rows, int index, Clock clock) {
        for (int i = index; i < rows.size(); i++) {
            var row = rows.get(i);
            var ref = row.getReference();
            if (!clock.instant().isBefore(row.getExpiresAt()) || included.contains(ref.getPatientId())
                    || (selected != null && (!ref.getRequestId().toString().equals(selected.sourceId())
                    || !ref.getPatientId().equals(selected.patientCode())))) continue;
            int next = i + 1;
            repository.loadApproval(ref, callback(status -> {
                if (status.patient || status.revocationOnly) { fail(); return; }
                if (!approved(status, clock)) {
                    findApproved(repository, rows, next, clock);
                    return;
                }
                repository.loadDraft(ref, callback(detail -> {
                    var source = detail.getSummary();
                    if (!ref.equals(source.getReference()) || !clock.instant().isBefore(source.getExpiresAt())
                            || !approved(status, clock)) { fail(); return; }
                    var draft = detail.getRequest().getDraft();
                    String name = draft.getLinkedParticipantName();
                    String phone = draft.getLinkedParticipantPhone();
                    if (name == null || name.trim().isEmpty() || phone == null
                            || !digits(phone).matches("0[0-9]{8,10}")) {
                        findApproved(repository, rows, next, clock);
                        return;
                    }
                    if (selected != null && (!Objects.equals(selected.name(), name)
                            || !Objects.equals(selected.maskedPhone(), mask(phone)))) { fail(); return; }
                    Entry entry = new Entry(ref.getRequestId().toString(), name, mask(phone), "", 0, 0, 0,
                            ref.getPatientId(), status.approval.getGrantId(), status.approval.getVersion(),
                            selected == null ? "" : digits(phone));
                    if (selected != null) {
                        // 원문을 읽는 동안 환자가 철회했을 수 있으므로 입력 직전에 승인 버전을 재확인한다.
                        repository.loadApproval(ref, callback(latest -> {
                            if (!approved(latest, clock) || !clock.instant().isBefore(source.getExpiresAt())) fail();
                            else result.onSuccess(List.of(entry));
                        }));
                        return;
                    }
                    included.add(ref.getPatientId());
                    entries.add(entry);
                    findApproved(repository, rows, next, clock);
                }));
            }));
            return;
        }
        finish();
    }

    private boolean approved(ApprovalStatus status, Clock clock) {
        return !status.patient && !status.revocationOnly && status.approval.canCreateAt(clock.instant())
                && (selected == null || (Objects.equals(selected.grantId(), status.approval.getGrantId())
                && selected.version() == status.approval.getVersion()));
    }

    private static String digits(String phone) { return phone.replace("-", "").replace(" ", ""); }

    private static String mask(String phone) {
        String number = phone == null ? "" : digits(phone);
        return number.matches("0[0-9]{8,10}") ? "***-****-" + number.substring(number.length() - 4) : "****";
    }

    private void finish() {
        if (selected == null) result.onSuccess(List.copyOf(entries));
        else fail();
    }

    private void fail() { result.onError("환자 정보를 다시 확인해 주세요."); }

    private <T> RepositoryCallback<T> callback(Consumer<T> success) {
        return new RepositoryCallback<>() {
            @Override public void onSuccess(T value) {
                if (!active.getAsBoolean()) return;
                if (value == null) fail();
                else success.accept(value);
            }
            @Override public void onError(String ignored) {
                if (active.getAsBoolean()) fail();
            }
        };
    }
}
