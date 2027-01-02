package com.bodeul.core.session;

import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.consent.AdultPatientGuardianSharingPolicy.InformationScope;
import com.bodeul.core.session.CompanionSessionService.SessionView;
import com.bodeul.core.session.CompanionSessionService.UpdateSessionCommand;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public final class StepNotePostgresFixture {
    private StepNotePostgresFixture() {}

    public static void verifyReception(NamedParameterJdbcTemplate jdbc, TransactionTemplate tx, UUID id,
                                       AppUser manager, AppUser guardian, Runnable hold) {
        var flags = new CompanionSessionProperties();
        var repo = new JdbcCompanionSessionRepository(jdbc, new ObjectMapper(), flags);
        var scopes = EnumSet.of(InformationScope.APPOINTMENT, InformationScope.CHAT);
        var service = new DefaultCompanionSessionService(repo, ignored -> {}, flags,
                (user, appointment, patientId, guardianId, scope) ->
                        user.role() != AppUserRole.GUARDIAN || scopes.contains(scope));
        SessionView before = service.getSession(manager, id);
        if (before.currentStepOrder() == 0) {
            long initial = before.version();
            before = tx.execute(s -> service.advanceSession(manager, id, initial));
        }
        assertThat(before.currentStepCode()).isEqualTo("RECEPTION_QUEUE");
        long version = before.version();
        SessionView saved = tx.execute(s -> service.updateSession(manager, id, reception(version, "10분 대기")));
        assertThat(saved.version()).isEqualTo(version + 1);
        assertThat(saved.guardianUpdate()).isEqualTo("10분 대기");
        assertThat(saved.stepNotes().values()).containsEntry("RECEPTION_QUEUE", "10분 대기");
        hold.run();
        assertThatThrownBy(() -> tx.execute(s -> service.updateSession(manager, id,
                reception(saved.version(), "20분 대기")))).isInstanceOf(CompanionSessionException.class);
        SessionView retained = service.getSession(manager, id);
        assertThat(retained.version()).isEqualTo(saved.version());
        assertThat(retained.stepNotes().values()).containsEntry("RECEPTION_QUEUE", "10분 대기");
        assertThat(service.getSession(guardian, id).guardianUpdate()).isEqualTo("10분 대기");
        scopes.remove(InformationScope.CHAT);
        assertThat(service.getSession(guardian, id).guardianUpdate()).isEmpty();
    }

    private static UpdateSessionCommand reception(long version, String value) {
        return new UpdateSessionCommand(version, value, null, null, null, null, null, null, null, null,
                null, null, new SessionStepNotes.Edit("RECEPTION_QUEUE", value));
    }

    public static void verify(NamedParameterJdbcTemplate jdbc, TransactionTemplate tx, UUID id,
                              AppUser manager, AppUser patient, AppUser guardian) {
        var flags = new CompanionSessionProperties();
        var repo = new JdbcCompanionSessionRepository(jdbc, new ObjectMapper(), flags);
        var scopes = EnumSet.of(InformationScope.APPOINTMENT);
        var service = new DefaultCompanionSessionService(repo, ignored -> {}, flags,
                (user, appointment, patientId, guardianId, scope) ->
                        user.role() != AppUserRole.GUARDIAN || scopes.contains(scope));
        SessionView session = service.getSession(manager, id);
        while (session.currentStepOrder() < 2) {
            long version = session.version();
            session = tx.execute(s -> service.advanceSession(manager, id, version));
        }
        long first = session.version();
        assertThatThrownBy(() -> tx.execute(s -> service.updateSession(manager, id,
                edit(first, "PAYMENT_EVIDENCE", "다른 단계")))).isInstanceOf(CompanionSessionException.class);
        for (String step : List.of("VITALS_CHECK", "CONSULTATION_SUPPORT", "CONSULTATION_SUMMARY",
                "PAYMENT_EVIDENCE", "PHARMACY_ROUTE")) {
            long v = session.version();
            SessionView saved = tx.execute(s -> service.updateSession(manager, id, edit(v, step, "기록 " + step)));
            assertThat(saved.stepNotes().values()).containsEntry(step, "기록 " + step);
            assertThat(saved.fieldPhotoNote()).isEmpty();
            assertThat(service.getSession(patient, id).stepNotes().values()).doesNotContainKey(step);
            assertThatThrownBy(() -> tx.execute(s -> service.updateSession(manager, id, edit(v, step, "오래된 요청"))))
                    .isInstanceOf(CompanionSessionException.class);
            session = tx.execute(s -> service.advanceSession(manager, id, saved.version()));
        }
        assertThat(session.stepNotes().values()).hasSize(5).containsEntry("VITALS_CHECK", "기록 VITALS_CHECK");
        for (boolean done : List.of(true, false, true)) {
            long version = session.version();
            session = tx.execute(s -> service.updateSession(manager, id, new UpdateSessionCommand(
                    version, null, null, null, null, null, null, null, done, null, null, null)));
            assertThat(session.stepNotes().receivedAt().isEmpty()).isEqualTo(!done);
            assertThat(session.stepNotes().values()).containsEntry("PHARMACY_ROUTE", "기록 PHARMACY_ROUTE");
        }
        var published = service.getMySessions(patient).stream().filter(item -> id.equals(item.id())).findFirst().orElseThrow();
        assertThat(published.stepNotes().values()).containsOnlyKeys(
                "VITALS_CHECK", "CONSULTATION_SUMMARY", "PAYMENT_EVIDENCE", "PHARMACY_ROUTE");
        assertThat(published.stepNotes().hospitalMinutes()).isNotNegative();
        assertThat(service.getSession(guardian, id).stepNotes().values()).isEmpty();
        scopes.add(InformationScope.REPORT);
        assertThat(service.getSession(guardian, id).stepNotes().values())
                .containsOnlyKeys("VITALS_CHECK", "CONSULTATION_SUMMARY", "PHARMACY_ROUTE");
        scopes.remove(InformationScope.REPORT);
        scopes.add(InformationScope.ATTACHMENT);
        assertThat(service.getSession(guardian, id).stepNotes().values()).containsOnlyKeys("PAYMENT_EVIDENCE");
        assertThat(service.getSession(guardian, id).stepNotes().hospitalMinutes()).isNull();
    }

    private static UpdateSessionCommand edit(long version, String step, String value) {
        return new UpdateSessionCommand(version, null, null, null, null, null, null, null, null, null,
                null, null, new SessionStepNotes.Edit(step, value));
    }
}
