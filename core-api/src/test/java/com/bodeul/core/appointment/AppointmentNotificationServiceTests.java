package com.bodeul.core.appointment;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import com.bodeul.core.appointment.AppointmentNotificationService.Kind;
import com.bodeul.core.appointment.AppointmentNotificationService.Notice;
import com.bodeul.core.appointment.AppointmentNotificationSource.Facts;
import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.consent.AdultPatientGuardianSharingPolicy.InformationScope;
import com.bodeul.core.consent.GuardianSharingConsentAccess;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AppointmentNotificationServiceTests {
    private static final UUID ID = UUID.randomUUID();
    private static final AppUser PATIENT = new AppUser(UUID.randomUUID(), "patient", AppUserRole.PATIENT);
    private static final AppUser GUARDIAN = new AppUser(UUID.randomUUID(), "guardian", AppUserRole.GUARDIAN);
    private static final AppUser MANAGER = new AppUser(UUID.randomUUID(), "manager", AppUserRole.MANAGER);
    private static final Instant DAY = Instant.parse("2026-01-02T10:00:00Z");
    private final GuardianSharingConsentAccess consent = mock(GuardianSharingConsentAccess.class);

    private AppointmentNotificationService service(Facts... rows) {
        return new AppointmentNotificationService((id, role) -> List.of(rows), consent);
    }

    private Facts fact(String status, Instant updated) {
        return new Facts(ID, PATIENT.id(), GUARDIAN.id(), MANAGER.id(), DAY, status, updated, "",
                null, DAY, DAY.plusSeconds(1), null, null, DAY.plusSeconds(5));
    }

    @Test
    void requiresCurrentParticipantAndPerBookingConsentOnEveryRead() {
        var inbox = service(fact("COMPLETED", DAY));
        when(consent.isAllowed(GUARDIAN, ID, PATIENT.id(), GUARDIAN.id(), InformationScope.APPOINTMENT))
                .thenReturn(true, false);
        assertThat(inbox.list(GUARDIAN)).extracting(Notice::kind)
                .containsExactly(Kind.COMPLETED, Kind.STARTED, Kind.MATCH_HISTORY);
        assertThat(inbox.list(GUARDIAN)).isEmpty();
        for (AppUserRole role : List.of(AppUserRole.PATIENT, AppUserRole.GUARDIAN, AppUserRole.MANAGER)) {
            assertThat(inbox.list(new AppUser(UUID.randomUUID(), "other", role))).isEmpty();
        }
        assertThatThrownBy(() -> inbox.list(new AppUser(UUID.randomUUID(), "admin", AppUserRole.ADMIN)))
                .isInstanceOf(AppointmentException.class);
    }

    @Test
    void canceledOrCompletedNeverSuggestPaymentOrOngoingCare() {
        for (AppUser user : List.of(PATIENT, MANAGER)) {
            assertThat(service(fact("CANCELED", DAY), fact("UNRECOGNIZED", DAY)).list(user))
                    .extracting(Notice::kind).containsExactly(Kind.CANCELED);
            assertThat(service(fact("COMPLETED", DAY)).list(user)).extracting(Notice::kind)
                    .containsExactly(Kind.COMPLETED, Kind.STARTED, Kind.MATCH_HISTORY);
            assertThat(service(fact("IN_PROGRESS", DAY)).list(user)).extracting(Notice::kind)
                    .containsExactly(Kind.STARTED, Kind.MATCH_HISTORY);
            assertThat(service(fact("MATCHED", DAY)).list(user)).extracting(Notice::kind)
                    .containsExactly(Kind.MATCHED);
        }
        verifyNoInteractions(consent);
    }

    @Test
    void usesRealSessionTimesAndDoesNotInferCompletionFromCareEnding() {
        var ended = new Facts(ID, PATIENT.id(), null, MANAGER.id(), DAY, "IN_PROGRESS", DAY, "",
                null, DAY, DAY, null, DAY.plusSeconds(10), null);
        var missing = new Facts(ID, PATIENT.id(), null, MANAGER.id(), DAY, "MATCHED", DAY, "",
                null, null, null, null, null, null);
        assertThat(service(ended, missing).list(PATIENT)).extracting(Notice::kind)
                .containsExactly(Kind.CARE_ENDED, Kind.STARTED, Kind.MATCH_HISTORY);
    }

    @Test
    void onlyPatientSeesUnexpiredSimulatedPayment() {
        Instant until = Instant.now().plusSeconds(3600);
        Instant expired = Instant.now().minusSeconds(1);
        var inbox = service(due(until), due(null), due(expired));
        assertThat(inbox.list(PATIENT)).containsExactlyInAnyOrder(new Notice(ID, Kind.PREVIEW_DEPOSIT_DUE,
                DAY.toEpochMilli(), DAY.toEpochMilli(), until.toEpochMilli()),
                new Notice(ID, Kind.PREVIEW_DEPOSIT_EXPIRED, DAY.toEpochMilli(), expired.toEpochMilli(), null));
        when(consent.isAllowed(GUARDIAN, ID, PATIENT.id(), GUARDIAN.id(), InformationScope.APPOINTMENT))
                .thenReturn(true);
        assertThat(inbox.list(GUARDIAN)).isEmpty();
        assertThat(inbox.list(MANAGER)).isEmpty();
    }

    private Facts due(Instant until) {
        return new Facts(ID, PATIENT.id(), GUARDIAN.id(), null, DAY, "REQUESTED", DAY, "PREVIEW_DEPOSIT_DUE",
                until, null, null, null, null, null);
    }

    @Test
    void settlementIsManagerOnlyAndCannotBeInferredFromEndOfCare() {
        var inbox = service(new Facts(ID, PATIENT.id(), null, MANAGER.id(), DAY, "COMPLETED", DAY,
                "PREVIEW_CARD_SIMULATED", null, null, null, null, DAY, DAY.plusSeconds(3)));
        assertThat(inbox.list(PATIENT)).extracting(Notice::kind).containsExactly(Kind.COMPLETED, Kind.CARE_ENDED);
        assertThat(inbox.list(MANAGER)).extracting(Notice::kind).containsExactly(Kind.PREVIEW_SETTLED, Kind.CARE_ENDED);
    }

    @Test
    void limitsAfterSortingByEventTime() {
        var inbox = service(IntStream.range(0, 120)
                .mapToObj(i -> fact("CANCELED", DAY.plusSeconds(i))).toArray(Facts[]::new));
        var result = inbox.list(PATIENT);
        assertThat(result).hasSize(100);
        assertThat(result.getLast().occurredAtMillis()).isEqualTo(DAY.plusSeconds(20).toEpochMilli());
    }
}
