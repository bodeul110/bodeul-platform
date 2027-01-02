package com.bodeul.core.session;

import java.util.List;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("postgres-booking-approval")
class PreviewRouteVideoPostgresTests {
    @Test
    void onlyCurrentManagerStepAndCurrentPublicationQualify() {
        String url = System.getenv("BOOKING_TEST_DB_URL");
        assertThat(url).matches("^jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]{1,5}/bodeul_guardian_booking_test$");
        var ds = new DriverManagerDataSource(url, System.getenv().getOrDefault("BOOKING_TEST_DB_USER", "postgres"),
                System.getenv("BOOKING_TEST_DB_PASSWORD"));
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
                    values(?,?,?,?,?,'PATIENT','검증 환자','서울대학교병원','신경과',now(),1800000000000,'2026-12-09',
                      'INDEPENDENT','ONE_WAY','ANY','MATCHED','CARD','NONE','AUTHORIZED',now())
                    """, appointment, patient.id(), guardian.id(), manager.id(), patient.id());
            sql.update("""
                    insert into bodeul.hospital_guides(id,hospital_name,department_name,step_contract_version,steps)
                    select ?, '서울대학교병원','신경과',1,jsonb_agg(jsonb_build_object('order',i,'code',
                      case i when 2 then 'HOSPITAL_ROUTE' when 12 then 'CARE_COMPLETION' when 13 then 'MANAGER_JOURNAL' else 'STEP_'||i end,
                      'title','합성 단계','description','') ||
                       case when i=2 then jsonb_build_object('videoAssetId','sample','videoAssetVersion','r1',
                       'videoFallbackText','지도 보기') else '{}'::jsonb end order by i) from generate_series(1,13) i
                    """, guide);
            sql.update("""
                    insert into bodeul.companion_sessions(id,appointment_request_id,manager_user_id,current_step_order,
                      current_status,guide_id,guide_revision,guide_step_contract_version,guide_steps_snapshot,guide_snapshot_source)
                    select ?,?,?,2,'MEETING',id,revision,1,steps,'HOSPITAL_GUIDE_STEP_CODE_V1'
                    from bodeul.hospital_guides where id=?
                    """, session, appointment, manager.id(), guide);
            var check = new PreviewRouteVideoAccess(new NamedParameterJdbcTemplate(ds));
            assertThat(check.permits(manager, session, "sample", "r1")).isTrue();
            assertThat(check.permits(patient, session, "sample", "r1")).isFalse();
            assertThat(check.permits(guardian, session, "sample", "r1")).isFalse();
            assertThat(check.permits(new AppUser(UUID.randomUUID(), "other", AppUserRole.MANAGER),
                    session, "sample", "r1")).isFalse();
            assertThat(check.permits(manager, session, "sample", "r2")).isFalse();
            assertThat(check.permits(manager, session, "wrong", "r1")).isFalse();
            sql.update("update bodeul.appointment_requests set department_name = '내과' where id=?", appointment);
            assertThat(check.permits(manager, session, "sample", "r1")).isFalse();
            sql.update("update bodeul.appointment_requests set department_name = '신경과' where id=?", appointment);
            sql.update("update bodeul.companion_sessions set current_step_order=3 where id=?", session);
            assertThat(check.permits(manager, session, "sample", "r1")).isFalse();
            sql.update("update bodeul.companion_sessions set current_step_order=2 where id=?", session);
            assertThat(check.permits(manager, session, "sample", "r1")).isTrue();
            sql.update("""
                    update bodeul.hospital_guides
                    set steps=jsonb_set(steps,'{1,videoAssetVersion}',to_jsonb('r2'::text)) where id=?
                    """, guide);
            assertThat(check.permits(manager, session, "sample", "r1")).isFalse();
        });
    }
}
