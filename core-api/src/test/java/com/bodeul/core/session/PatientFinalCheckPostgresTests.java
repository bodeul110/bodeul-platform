package com.bodeul.core.session;

import java.util.List;
import java.util.UUID;
import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.consent.AdultPatientGuardianSharingPolicy.InformationScope;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

@Tag("postgres-final-check")
class PatientFinalCheckPostgresTests {
    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    void assignedManagerEndsOnceAndAuthorizedReadersReceiveTheSeparateNote(
            boolean enforceCompletion, boolean retryReport) {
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
            props.setCompletionEnforcement(enforceCompletion);
            var repo = new JdbcCompanionSessionRepository(new NamedParameterJdbcTemplate(ds), new ObjectMapper(), props) {
                private boolean failOnce = retryReport;

                @Override
                public ReportRecord saveReportAndMarkReady(UUID id, ReportMutation report) {
                    // 첫 생성만 중단한다. 실패 기록과 재시도는 실제 저장소로 검증한다.
                    if (failOnce) {
                        failOnce = false;
                        throw new IllegalStateException("합성 리포트 생성 실패");
                    }
                    return super.saveReportAndMarkReady(id, report);
                }
            };
            var scopes = java.util.EnumSet.allOf(InformationScope.class);
            var events = new java.util.ArrayList<Object>();
            var service = new DefaultCompanionSessionService(repo, events::add, props,
                    (user, a, p, g, scope) -> scopes.contains(scope));
            sql.execute("set local role bodeul_core_runtime");
            var form = new PatientFinalCheck("NORMAL", true, true, "가".repeat(498) + "\n끝");
            // V28 서버 호환: 아직 테이블이 없으면 원문 저장도 현장 종료도 하지 않는다.
            sql.execute("reset role");
            sql.execute("alter table bodeul.companion_final_checks rename to hidden_final_checks");
            sql.execute("set local role bodeul_core_runtime");
            assertThat(repo.findStepNotes(List.of(session))).isEmpty();
            assertThatThrownBy(() -> service.getFinalCheck(manager, session))
                    .isInstanceOfSatisfying(CompanionSessionException.class,
                            error -> assertThat(error.error()).isEqualTo("companion_final_check_unavailable"));
            assertThatThrownBy(() -> service.writeFinalCheck(manager, session, 0, form, true))
                    .isInstanceOfSatisfying(CompanionSessionException.class,
                            error -> assertThat(error.error()).isEqualTo("companion_final_check_unavailable"));
            assertThat(service.getSession(manager, session).careEndedAt()).isBlank();
            sql.execute("reset role");
            sql.execute("alter table bodeul.hidden_final_checks rename to companion_final_checks");
            sql.execute("set local role bodeul_core_runtime");
            var draft = service.writeFinalCheck(manager, session, 0, form, false);
            assertThat(service.getFinalCheck(manager, session)).isEqualTo(draft);
            var other = new AppUser(UUID.randomUUID(), "qa-not-assigned", AppUserRole.MANAGER);
            assertThatThrownBy(() -> service.getFinalCheck(other, session)).isInstanceOf(CompanionSessionException.class);
            assertThatThrownBy(() -> service.writeFinalCheck(other, session, draft.revision(), form, true))
                    .isInstanceOf(CompanionSessionException.class);
            scopes.remove(InformationScope.LOCATION);
            assertThatThrownBy(() -> service.writeFinalCheck(manager, session, draft.revision(), form, true))
                    .isInstanceOf(CompanionSessionException.class);
            assertThat(service.getSession(manager, session).careEndedAt()).isBlank();
            scopes.add(InformationScope.LOCATION);
            var result = service.writeFinalCheck(manager, session, draft.revision(), form, true);
            assertThat(service.writeFinalCheck(manager, session, draft.revision(), form, true)).isEqualTo(result);
            assertThat(events.stream().filter(CompanionArrivalRequestedEvent.class::isInstance).count()).isOne();
            assertThatThrownBy(() -> service.getFinalCheck(manager, session)).isInstanceOf(CompanionSessionException.class);
            var ended = service.getSession(manager, session);
            assertThat(ended.currentStepCode()).isEqualTo("MANAGER_JOURNAL");
            assertThat(ended.careEndedAt()).isNotBlank();
            // 혼합 버전에서는 종료 직전 상태를 유지하더라도 종료 경계와 매니저 제한은 같다.
            String expectedStatus = enforceCompletion ? "CARE_ENDED" : "IN_TREATMENT";
            assertThat(ended.currentStatus()).isEqualTo(expectedStatus);
            assertThat(sql.queryForObject("select current_status from bodeul.companion_sessions where id=?",
                    String.class, session)).isEqualTo(expectedStatus);
            assertThat(ended.reportGenerationStatus()).isEqualTo("NOT_REQUESTED");
            assertThat(ended.reportGenerationAttempts()).isZero();
            assertThatThrownBy(() -> service.getReport(manager, session))
                    .isInstanceOfSatisfying(CompanionSessionException.class, error -> {
                        assertThat(error.status().value()).isEqualTo(403);
                        assertThat(error.error()).isEqualTo("companion_session_permission_denied");
                    });
            assertThat(ended.blockedReason()).isEqualTo("CARE_ENDED_PENDING_COMPLETION");
            var command = new CompanionSessionService.SubmitReportCommand(
                    ended.version(), "진료 요약", "", "", "", "", "", "", "", "", "매니저 일지");
            if (retryReport) {
                assertThatThrownBy(() -> service.submitReport(manager, session, command))
                        .isInstanceOfSatisfying(CompanionSessionException.class,
                                error -> assertThat(error.error()).isEqualTo("companion_session_report_generation_failed"));
                var failed = service.getSession(manager, session);
                assertThat(failed.reportGenerationStatus()).isEqualTo("FAILED");
                assertThat(failed.reportGenerationAttempts()).isOne();
                assertThat(sql.queryForObject("select count(*) from bodeul.session_reports where companion_session_id=?",
                        Integer.class, session)).isZero();
                assertThat(failed.blockedReason()).isEqualTo("REPORT_RETRY_REQUIRED");
                assertThat(failed.careEndedAt()).isEqualTo(ended.careEndedAt());
            }
            var receipt = service.submitReport(manager, session, command);
            assertThat(receipt.guardianFinalNote()).isEmpty();
            assertThat(service.submitReport(manager, session, command)).isEqualTo(receipt);
            var completed = service.getSession(manager, session);
            assertThat(completed.currentStatus()).isEqualTo("COMPLETED");
            assertThat(completed.reportGenerationStatus()).isEqualTo("READY");
            assertThat(sql.queryForObject("select count(*) from bodeul.session_reports where companion_session_id=?",
                    Integer.class, session)).isOne();
            assertThat(completed.reportGenerationAttempts()).isEqualTo(retryReport ? 2 : 1);
            assertThat(completed.careEndedAt()).isEqualTo(ended.careEndedAt());
            assertThatThrownBy(() -> service.getReport(manager, session))
                    .isInstanceOfSatisfying(CompanionSessionException.class, error -> {
                        assertThat(error.status().value()).isEqualTo(403);
                        assertThat(error.error()).isEqualTo("companion_session_permission_denied");
                    });
            assertThat(service.getReport(patient, session).guardianFinalNote()).isEqualTo(form.guardianNote());
            assertThat(service.getSession(patient, session).managerJournal()).isEqualTo("매니저 일지");
            assertThat(service.getReport(guardian, session).guardianFinalNote()).isEqualTo(form.guardianNote());
            scopes.remove(InformationScope.REPORT);
            assertThatThrownBy(() -> service.getReport(guardian, session))
                    .isInstanceOfSatisfying(CompanionSessionException.class, error -> {
                        assertThat(error.status().value()).isEqualTo(403);
                        assertThat(error.error()).isEqualTo("companion_session_permission_denied");
                    });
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
            sql.execute("reset role");
            sql.execute("alter table bodeul.companion_final_checks rename to hidden_final_checks");
            sql.execute("set local role bodeul_core_runtime");
            var legacyReport = service.getReport(patient, session);
            assertThat(legacyReport.summary()).isEqualTo("진료 요약");
            assertThat(legacyReport.guardianFinalNote()).isEmpty();
        });
    }
}
