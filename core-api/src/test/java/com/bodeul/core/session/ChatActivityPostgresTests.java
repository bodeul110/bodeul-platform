package com.bodeul.core.session;

import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.consent.AdultPatientGuardianSharingPolicy.InformationScope;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("postgres-booking-approval")
class ChatActivityPostgresTests {
    @Test
    void onlyVisibleMessagesAfterMyReadPositionContributeToUnread() {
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
                    values(?,?,?,?,?,'PATIENT','검증 환자','합성 병원','검증과',now(),1800000000000,'2026-12-09',
                      'INDEPENDENT','ONE_WAY','ANY','MATCHED','CARD','NONE','AUTHORIZED',now())
                    """, appointment, patient.id(), guardian.id(), manager.id(), patient.id());
            sql.update("""
                    insert into bodeul.hospital_guides(id,hospital_name,department_name,step_contract_version,steps)
                    select ?, '채팅 합성 병원','검증과',1,jsonb_agg(jsonb_build_object('order',i,'code',
                      case i when 12 then 'CARE_COMPLETION' when 13 then 'MANAGER_JOURNAL' else 'STEP_'||i end,
                      'title','합성 단계','description','') order by i) from generate_series(1,13) i
                    """, guide);
            sql.update("""
                    insert into bodeul.companion_sessions(id,appointment_request_id,manager_user_id,current_step_order,
                      current_status,guide_id,guide_revision,guide_step_contract_version,guide_steps_snapshot,guide_snapshot_source)
                    select ?,?,?,12,'IN_TREATMENT',id,revision,1,steps,'HOSPITAL_GUIDE_STEP_CODE_V1'
                    from bodeul.hospital_guides where id=?
                    """, session, appointment, manager.id(), guide);
            var scopes = EnumSet.of(InformationScope.APPOINTMENT, InformationScope.CHAT);
            var repo = new JdbcCompanionRealtimeRepository(new NamedParameterJdbcTemplate(ds));
            var service = new ChatActivityService(repo, (user, appt, client, linked, scope) ->
                    appointment.equals(appt) && patient.id().equals(client) && guardian.id().equals(linked)
                            && scopes.contains(scope));
            sql.execute("set local role bodeul_core_runtime");
            assertThat(service.list(patient, true))
                    .containsExactly(new ChatActivityService.Item(appointment.toString(), 0, false, 0, null));
            assertThat(service.list(new AppUser(UUID.randomUUID(), "other", AppUserRole.PATIENT), true)).isEmpty();
            sql.execute("reset role");
            UUID first = new UUID(0, 1);
            UUID next = new UUID(0, 2);
            for (UUID id : List.of(first, next)) {
                sql.update("""
                        insert into bodeul.companion_chat_messages
                            (id, companion_session_id, client_message_id, sender_user_id, sender_role, body, sent_at)
                        values (?, ?, gen_random_uuid(), ?, 'MANAGER', '합성 내용', now() - interval '1 hour')
                        """, id, session, manager.id());
            }
            sql.update("""
                    insert into bodeul.companion_chat_messages
                        (companion_session_id, client_message_id, sender_user_id, sender_role, body, sent_at, expires_at, deleted_at)
                    values (?,gen_random_uuid(),?,'PATIENT','내 글',now()-interval '30 minutes',null,null),
                           (?,gen_random_uuid(),?,'MANAGER','만료',now()-interval '10 minutes',now()-interval '5 minutes',null),
                           (?,gen_random_uuid(),?,'MANAGER','삭제',now()-interval '1 minute',null,now())
                    """, session, patient.id(), session, manager.id(), session, manager.id());
            long latest = sql.queryForObject("select (extract(epoch from (now()-interval '30 minutes')) * 1000)::bigint", Long.class);
            sql.execute("set local role bodeul_core_runtime");
            var original = service.list(patient, false).getFirst();
            assertThat(original.unread()).isTrue();
            assertThat(original.unreadCount()).isNull();
            assertThat(original.preview()).isNull();
            var summary = service.list(patient, true).getFirst();
            assertThat(Math.abs(summary.lastMessageAtMillis() - latest)).isLessThanOrEqualTo(1);
            assertThat(summary.unread()).isTrue();
            assertThat(summary.unreadCount()).isEqualTo(2);
            assertThat(summary.preview()).isEqualTo("내 글");
            assertThat(summary.toString()).doesNotContain("내 글");
            assertThat(repo.findReadReceipts(session)).isEmpty();
            repo.upsertReadReceipt(session, patient.id(), first).orElseThrow();
            assertThat(service.list(patient, true).getFirst().unreadCount()).isEqualTo(1);
            repo.upsertReadReceipt(session, patient.id(), next).orElseThrow();
            assertThat(service.list(patient, true).getFirst().unread()).isFalse();
            assertThat(service.list(manager, true).getFirst().unreadCount()).isEqualTo(1);
            assertThat(service.list(guardian, true).getFirst().unreadCount()).isEqualTo(3);
            scopes.remove(InformationScope.CHAT);
            assertThat(service.list(guardian, true)).isEmpty();
            scopes.add(InformationScope.CHAT);
            scopes.remove(InformationScope.APPOINTMENT);
            assertThat(service.list(guardian, true)).isEmpty();
            scopes.add(InformationScope.APPOINTMENT);
            assertThat(repo.findReadReceipts(session)).hasSize(1);
            sql.execute("reset role");
            sql.update("""
                    insert into bodeul.companion_chat_messages
                        (companion_session_id, client_message_id, sender_user_id, sender_role, body, sent_at)
                    select ?, gen_random_uuid(), ?, 'MANAGER', '첫줄' || chr(10) || repeat('가', 90), now()
                    from generate_series(1, 103)
                    """, session, manager.id());
            sql.update("update bodeul.companion_sessions set care_ended_at = now() where id = ?", session);
            sql.execute("set local role bodeul_core_runtime");
            assertThat(service.list(manager, true)).isEmpty();
            assertThat(service.list(guardian, true)).isEmpty();
            var capped = service.list(patient, true).getFirst();
            assertThat(capped.unreadCount()).isEqualTo(100);
            assertThat(capped.preview()).isEqualTo("첫줄 " + "가".repeat(61));
            assertThat(repo.leaveCompletedChat(session, patient.id())).isFalse();
            sql.execute("reset role");
            sql.update("update bodeul.appointment_requests set status='COMPLETED' where id=?", appointment);
            sql.update("update bodeul.companion_sessions set current_status='COMPLETED', completed_at=now() where id=?", session);
            sql.execute("set local role bodeul_core_runtime");
            assertThat(repo.leaveCompletedChat(session, manager.id())).isFalse();
            assertThat(repo.leaveCompletedChat(session, guardian.id())).isFalse();
            assertThat(repo.leaveCompletedChat(session, patient.id())).isTrue();
            assertThat(repo.leaveCompletedChat(session, patient.id())).isTrue();
            assertThat(repo.hasLeftChat(session, manager.id())).isFalse();
            assertThat(repo.upsertReadReceipt(session, patient.id(), next)).isEmpty();
            assertThat(service.list(patient, true)).isEmpty();
            assertThat(sql.queryForObject("select count(*) from bodeul.companion_chat_messages where companion_session_id=?",
                    Integer.class, session)).isEqualTo(108);
            sql.execute("reset role");
            sql.update("delete from bodeul.companion_chat_read_receipts where companion_session_id=?", session);
            sql.execute("set local role bodeul_core_runtime");
            assertThat(repo.leaveCompletedChat(session, patient.id())).isTrue();
            assertThat(service.list(patient, false)).isEmpty();
        });
    }
}
