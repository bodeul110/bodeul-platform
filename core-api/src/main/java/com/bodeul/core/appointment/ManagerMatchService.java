package com.bodeul.core.appointment;

import java.util.List;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.auth.FirebaseAccountStatus;
import com.bodeul.core.auth.ManagerDocumentApproval;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile({"database", "manager-match-test"})
class ManagerMatchService {

    // 배정 전에는 일반 AppointmentView를 사용하지 않는다.
    record Offer(UUID id, long version, String hospitalName, String appointmentAt, String hospitalAppointmentAt) {}

    private final ManagerMatchRepository repository;
    private final FirebaseAccountStatus accounts;
    private final ManagerDocumentApproval approvals;
    private final boolean enabled;

    ManagerMatchService(ManagerMatchRepository repository, FirebaseAccountStatus accounts,
            ManagerDocumentApproval approvals, @Value("${bodeul.manager-matching.enabled:false}") boolean enabled) {
        this.repository = repository;
        this.accounts = accounts;
        this.approvals = approvals;
        this.enabled = enabled;
    }

    List<Offer> list(AppUser user) {
        requireApprovedManager(user);
        return repository.list(user.id());
    }

    UUID claim(AppUser user, UUID appointmentId, long version) {
        requireApprovedManager(user);
        return repository.claim(appointmentId, user.id(), version);
    }

    void release(AppUser user, UUID appointmentId, CancellationRequest request) {
        requireApprovedManager(user);
        repository.release(appointmentId, user.id(), request);
    }

    void requireEnabled() {
        if (!enabled) throw AppointmentException.matchingUnavailable();
    }

    FirebaseAccountStatus.Account requireApprovedManager(AppUser user) {
        if (user == null || user.role() != AppUserRole.MANAGER) throw AppointmentException.matchingForbidden();
        requireEnabled();
        // 조회 후 비활성화·재심사로 전환된 경우도 차단한다. 외부 조회 동안 DB 잠금을 잡지 않는다.
        try {
            var account = accounts.lookup(user.firebaseUid());
            if (!account.active() || !approvals.approved(user.firebaseUid())) {
                throw AppointmentException.matchingForbidden();
            }
            return account;
        } catch (FirebaseAccountStatus.UnavailableException unavailable) {
            throw AppointmentException.matchingUnavailable();
        }
    }
}
