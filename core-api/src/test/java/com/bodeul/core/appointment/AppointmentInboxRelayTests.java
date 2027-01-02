package com.bodeul.core.appointment;

import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.consent.AdultPatientGuardianSharingPolicy.InformationScope;
import com.bodeul.core.consent.GuardianSharingConsentAccess;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class AppointmentInboxRelayTests {
    private final AppointmentRepository appointments = mock(AppointmentRepository.class);
    private final GuardianSharingConsentAccess consent = mock(GuardianSharingConsentAccess.class);
    private final AppointmentInboxRefresh.Sender sender = mock(AppointmentInboxRefresh.Sender.class);
    private final AppointmentInboxRelay relay = new AppointmentInboxRelay(appointments, consent, sender);
    private final UUID id = UUID.randomUUID(), patient = UUID.randomUUID(), guardian = UUID.randomUUID(),
            manager = UUID.randomUUID();

    @AfterEach void close() { relay.stop(); }

    private void bound(String status) {
        var row = mock(AppointmentRepository.AppointmentRecord.class);
        when(row.id()).thenReturn(id);
        when(row.status()).thenReturn(status);
        when(row.patientUserId()).thenReturn(patient);
        when(row.guardianUserId()).thenReturn(guardian);
        when(row.managerUserId()).thenReturn(manager);
        when(appointments.findById(id)).thenReturn(Optional.of(row));
    }

    @Test void releasedOrAwaitingDepositCannotSignalFormerManagerOrGuardian() {
        var event = new AppointmentInboxRefresh(id, false);
        assertThat(relay.recipients(event)).isEmpty();
        bound("REQUESTED");
        assertThat(relay.recipients(event)).containsExactly(patient);
        bound("MATCHED");
        assertThat(relay.recipients(new AppointmentInboxRefresh(id, true))).containsExactly(patient);
        verifyNoInteractions(consent, sender);
    }

    @Test void participantsAndSharingAreCheckedAgainBeforeDispatch() {
        bound("IN_PROGRESS");
        var event = new AppointmentInboxRefresh(id, false);
        when(consent.isAllowed(new AppUser(guardian, "", AppUserRole.GUARDIAN), id, patient,
                guardian, InformationScope.APPOINTMENT)).thenReturn(true, false);
        assertThat(relay.recipients(event)).containsExactly(patient, manager, guardian);
        assertThat(relay.recipients(event)).containsExactly(patient, manager);
        when(appointments.findById(id)).thenReturn(Optional.empty());
        assertThat(relay.recipients(event)).isEmpty();
    }

}
