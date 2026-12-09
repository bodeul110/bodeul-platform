package com.bodeul.core.session;

import java.util.List;
import java.util.UUID;
import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.consent.AdultPatientGuardianSharingPolicy.InformationScope;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

@Tag("postgres-final-check")
class PatientFinalCheckPostgresTests {
    @Test void assignedManagerEndsOnceAndAuthorizedReadersReceiveTheSeparateNote() {
        String url = System.getenv("FINAL_CHECK_TEST_DB_URL");
        assertThat(url).matches("^jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]{1,5}/bodeul_finalcheck_test$");
        var ds = new DriverManagerDataSource(url, "postgres", System.getenv("FINAL_CHECK_TEST_DB_PASSWORD"));
        var sql = new JdbcTemplate(ds);
        new TransactionTemplate(new DataSourceTransactionManager(ds)).executeWithoutResult(tx -> {
            tx.setRollbackOnly();
            var patient = new AppUser(UUID.randomUUID(), "qa-patient", AppUserRole.PATIENT);
            var guardian = new AppUser(UUID.randomUUID(), "qa-guardian", AppUserRole.GUARDIAN);
            var manager = new AppUser(UUID.randomUUID(), "qa-manager", AppUserRole.MANAGER);
            for (var user : List.of(patient, guardian, manager)) {
                sql.update("insert into bodeul.app_users(id,firebase_uid,role) values (?,?,?)",
                        user.id(), user.id().toString(), user.role().name());
            }
            UUID appointment = UUID.randomUUID(), session = UUID.randomUUID(), guide = UUID.randomUUID();
            sql.update("""
                    insert into bodeul.appointment_requests(id, patient_user_id, guardian_user_id, manager_user_id,
                      requester_user_id,requester_role,patient_name,hospital_name,department_name,appointment_at,
                      appointment_at_epoch_millis,appointment_date_key,mobility_support_code,trip_type_code,
                      manager_gender_preference_code,status,payment_method_code,coupon_code,payment_status_code,created_at)
                    values(?,?,?,?,?,'PATIENT','검증 환자','합성 병원','검증과',now(),1800000000000,'2026-12-09',
                      'INDEPENDENT','ONE_WAY','ANY','MATCHED','CARD','NONE','AUTHORIZED',now())
                    """, appointment, patient.id(), guardian.id(), manager.id(), patient.id());
            sql.update("""
                    insert into bodeul.hospital_guides(id,hospital_name,department_name,step_contract_version,steps)
                    select ?, '합성 병원','검증과',1,jsonb_agg(jsonb_build_object('order',i,'code',
                      case i when 12 then 'CARE_COMPLETION' when 13 then 'MANAGER_JOURNAL' else 'STEP_'||i end,
                      'title','합성 단계','description','') order by i) from generate_series(1,13) i
                    """, guide);
            sql.update("""
                    insert into bodeul.companion_sessions(id,appointment_request_id,manager_user_id,current_step_order,
                      current_status,guide_id,guide_revision,guide_step_contract_version,guide_steps_snapshot,guide_snapshot_source)
                    select ?,?,?,12,'IN_TREATMENT',id,revision,1,steps,'HOSPITAL_GUIDE_STEP_CODE_V1'
                    from bodeul.hospital_guides where id=?
                    """, session, appointment, manager.id(), guide);
            var props = new CompanionSessionProperties();
            var repo = new JdbcCompanionSessionRepository(new NamedParameterJdbcTemplate(ds), new ObjectMapper(), props);
            var scopes = java.util.EnumSet.allOf(InformationScope.class);
            var service = new DefaultCompanionSessionService(repo, ignored -> {}, props,
                    (user, a, p, g, scope) -> scopes.contains(scope));
            sql.execute("set local role bodeul_core_runtime");
            var form = new PatientFinalCheck("NORMAL", true, false, "별도로 작성한 전달사항");
            var draft = service.writeFinalCheck(manager, session, 0, form, false);
            assertThat(service.getFinalCheck(manager, session)).isEqualTo(draft);
            var result = service.writeFinalCheck(manager, session, draft.revision(), form, true);
            assertThat(service.writeFinalCheck(manager, session, draft.revision(), form, true)).isEqualTo(result);
            var ended = service.getSession(manager, session);
            assertThat(ended.currentStepCode()).isEqualTo("MANAGER_JOURNAL");
            assertThat(ended.careEndedAt()).isNotBlank();
            var receipt = service.submitReport(manager, session, new CompanionSessionService.SubmitReportCommand(
                    ended.version(), "진료 요약", "", "", "", "", "", "", "", "", "매니저 일지"));
            assertThat(receipt.guardianFinalNote()).isEmpty();
            assertThat(service.getReport(patient, session).guardianFinalNote()).isEqualTo(form.guardianNote());
            assertThat(service.getSession(patient, session).managerJournal()).isEqualTo("매니저 일지");
            assertThat(service.getReport(guardian, session).guardianFinalNote()).isEqualTo(form.guardianNote());
            scopes.remove(InformationScope.REPORT);
            assertThatThrownBy(() -> service.getReport(guardian, session)).isInstanceOf(CompanionSessionException.class);
            assertThat(service.getReport(patient, session).guardianFinalNote()).isEqualTo(form.guardianNote());
            sql.execute("reset role");
            for (String role : List.of("anon","authenticated","service_role","bodeul_admin_runtime","bodeul_retention_runtime")) {
                assertThat(sql.queryForObject("select has_table_privilege(?,'bodeul.companion_final_checks','select')",
                        Boolean.class, role)).as(role).isFalse();
            }
            sql.update("update bodeul.companion_final_checks set expires_at=now()-interval '1 hour',legal_hold_until=now()+interval '1 day' where session_id=?", session);
            assertThat(repo.findFinalCheck(session)).isEmpty();
            sql.execute("set local role bodeul_retention_runtime");
            UUID job = sql.queryForObject("select bodeul.begin_retention_job('APPLY',now(),now())",UUID.class);
            assertThat(sql.queryForObject("select bodeul.process_expired_final_checks(?,false,500)",Long.class,job)).isZero();
            assertThat(sql.queryForObject("select bodeul.process_expired_final_checks(?,true,500)",Long.class,job)).isZero();
            sql.execute("reset role");
            sql.update("update bodeul.companion_final_checks set legal_hold_until=null where session_id=?",session);
            sql.execute("set local role bodeul_retention_runtime");
            assertThat(sql.queryForObject("select bodeul.process_expired_final_checks(?,false,500)",Long.class,job)).isOne();
            assertThat(sql.queryForObject("select bodeul.process_expired_final_checks(?,true,500)",Long.class,job)).isOne();
            assertThat(sql.queryForObject("select bodeul.process_expired_final_checks(?,true,500)",Long.class,job)).isZero();
        });
    }
}
