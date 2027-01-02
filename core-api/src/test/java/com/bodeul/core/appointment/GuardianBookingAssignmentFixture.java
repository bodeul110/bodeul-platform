package com.bodeul.core.appointment;

import java.sql.SQLException;
import java.util.UUID;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 격리 예약 DB의 합성 예약 한 건에만 입금·배정 자료를 붙인다. */
final class GuardianBookingAssignmentFixture implements AutoCloseable {
    private final JdbcTemplate owner;
    private final JdbcTemplate core;
    private final JdbcTemplate admin;
    private final UUID appointment;
    private UUID guide;
    private final UUID actor = UUID.randomUUID();
    private final UUID confirmation = UUID.randomUUID();
    final UUID first = UUID.randomUUID();
    final UUID second = UUID.randomUUID();

    GuardianBookingAssignmentFixture(JdbcTemplate owner, JdbcTemplate core, JdbcTemplate admin, UUID appointment) {
        this.owner = owner;
        this.core = core;
        this.admin = admin;
        this.appointment = appointment;
    }

    void allowReception() {
        guide = owner.queryForObject("""
                insert into bodeul.hospital_guides (hospital_name, department_name, step_contract_version, steps)
                select hospital_name, department_name, 1,
                  '[{"order":1,"code":"RECEPTION_QUEUE","title":"접수","description":"검증"},
                    {"order":2,"code":"CARE_COMPLETION","title":"최종 확인","description":"검증"}]'::jsonb
                from bodeul.appointment_requests where id = ? returning id
                """, UUID.class, appointment);
    }

    void allowStepNotes() {
        guide = owner.queryForObject("""
                insert into bodeul.hospital_guides (hospital_name, department_name, step_contract_version, steps)
                select hospital_name, department_name, 1,
                  '[{"order":1,"code":"HOSPITAL_ROUTE","title":"입성","description":"검증"},
                    {"order":2,"code":"VITALS_CHECK","title":"기초 측정","description":"검증"},
                    {"order":3,"code":"CONSULTATION_SUPPORT","title":"진료 보조","description":"검증"},
                    {"order":4,"code":"CONSULTATION_SUMMARY","title":"답변","description":"검증"},
                    {"order":5,"code":"PAYMENT_EVIDENCE","title":"수납","description":"검증"},
                    {"order":6,"code":"PHARMACY_ROUTE","title":"약국","description":"검증"},
                    {"order":7,"code":"MEDICATION_CONFIRMATION","title":"복약","description":"검증"},
                    {"order":8,"code":"CARE_COMPLETION","title":"최종 확인","description":"검증"}]'::jsonb
                from bodeul.appointment_requests where id = ? returning id
                """, UUID.class, appointment);
    }

    void allowDirectMatching() {
        guide = owner.queryForObject("""
                insert into bodeul.hospital_guides (hospital_name, department_name, step_contract_version, steps)
                select hospital_name, department_name, 1,
                    '[{"order":1,"code":"CARE_COMPLETION","title":"최종 확인","description":"테스트"}]'::jsonb
                from bodeul.appointment_requests where id = ? returning id
                """, UUID.class, appointment);
    }

    UUID claim(UUID manager, long version) {
        return core.queryForObject("select bodeul.claim_manager_match(?, ?, ?)", UUID.class,
                appointment, manager, version);
    }

    boolean offered(UUID manager) {
        return Boolean.TRUE.equals(core.queryForObject(
                "select exists(select 1 from bodeul.manager_match_offers(?) where appointment_id = ?)",
                Boolean.class, manager, appointment));
    }

    void verifyDirectAccess(UUID patient) {
        assertState("42501", () -> admin.queryForObject(
                "select bodeul.claim_manager_match(?, ?, 1)", UUID.class, appointment, first));
        assertState("42501", () -> claim(patient, 1));
        assertState("42501", () -> claim(actor, 1));
        assertState("40001", () -> claim(first, 0));
        assertThat(core.queryForObject("""
                select not has_table_privilege(current_user,
                    'bodeul.companion_session_assignment_audits', 'INSERT')
                """, Boolean.class)).isTrue();
        owner.update("update bodeul.admin_role_assignments set admin_role = 'DEVELOPER' where admin_user_id = ?", actor);
        try {
            assertState("42501", () -> assign(first));
        } finally {
            owner.update("update bodeul.admin_role_assignments set admin_role = 'OPERATIONS' where admin_user_id = ?", actor);
        }
    }

    void createActors() {
        owner.update("""
                insert into bodeul.app_users (id, firebase_uid, role, name, phone, email) values
                (?, ?, 'MANAGER', '첫 매니저', '', ''),
                (?, ?, 'MANAGER', '둘째 매니저', '', ''),
                (?, ?, 'ADMIN', '테스트 관리자', '', '')
                """, first, first.toString(), second, second.toString(), actor, actor.toString());
        owner.update("""
                insert into bodeul.admin_role_assignments (admin_user_id, admin_role, grant_reason)
                values (?, 'OPERATIONS', '격리 DB의 합성 입금과 배정 검증')
                """, actor);
    }

    void prepareAndConfirm(UUID patient, int amount) {
        createActors();
        assertState("P0001", () -> assign(admin, first, 0));
        if (guide != null) {
            assertThat(offered(first)).isFalse();
            assertState("P0002", () -> claim(first, 0));
        }
        core.queryForMap("select * from bodeul.set_bank_transfer_depositor(?, ?, ?, 0, '테스트 입금자')",
                appointment, patient, UUID.randomUUID());
        confirm(amount);
        assertState("40001", () -> assign(admin, first, 0));
        assertState("42501", () -> assign(core, first, 1));
    }

    private void confirm(int amount) {
        admin.queryForMap("""
                select * from bodeul.transition_appointment_bank_transfer_payment(
                    ?, ?, ?, 1, 'DEPOSIT_CONFIRMED', ?, '검증용 예약 금액과 입금액 일치 확인')
                """, appointment, actor, confirmation, amount);
    }

    UUID assign(UUID manager) {
        return assign(admin, manager, 1);
    }

    private UUID assign(JdbcTemplate caller, UUID manager, long version) {
        return caller.queryForObject(
                "select bodeul.assign_companion_session(?, ?, ?, ?, '동일한 예약의 동시 배정 검증')",
                UUID.class, appointment, manager, actor, version);
    }

    static void assertState(String state, ThrowingCallable operation) {
        assertThatThrownBy(operation).rootCause().isInstanceOfSatisfying(SQLException.class,
                cause -> assertThat(cause.getSQLState()).isEqualTo(state));
    }

    String paymentHistory() {
        return owner.queryForObject("""
                select jsonb_build_object(
                    'payment', to_jsonb(p),
                    'events', (select jsonb_agg(to_jsonb(e) order by to_jsonb(e))
                        from bodeul.appointment_payment_events e
                        where e.appointment_request_id = p.appointment_request_id),
                    'audits', (select jsonb_agg(to_jsonb(a) order by to_jsonb(a))
                        from bodeul.admin_access_audits a
                        where a.resource_type = 'APPOINTMENT_PAYMENT' and a.resource_id = p.appointment_request_id::text)
                )::text from bodeul.appointment_bank_transfer_payments p where p.appointment_request_id = ?
                """, String.class, appointment);
    }

    void assertOnlyAssignment(UUID manager, UUID session, int amount) {
        assertOnlyAssignment(manager, session, amount, false);
    }

    void assertOnlyAssignment(UUID manager, UUID session, int amount, boolean direct) {
        // 입금 확인 응답이 유실돼 매칭 이후 같은 작업을 재시도해도 결제·예약 버전은 유지된다.
        confirm(amount);
        assertState("P0003", () -> confirm(amount + 1));
        assertThat(owner.queryForObject("""
                select status = 'MATCHED' and manager_user_id = ? and version = 2
                    and payment_status_code = 'DEPOSIT_CONFIRMED'
                from bodeul.appointment_requests where id = ?
                """, Boolean.class, manager, appointment)).isTrue();
        assertThat(owner.queryForList("""
                select id = ? and manager_user_id = ? from bodeul.companion_sessions
                where appointment_request_id = ?
                """, Boolean.class, session, manager, appointment)).containsExactly(true);
        assertThat(owner.queryForList("""
                select companion_session_id = ? and assigned_manager_user_id = ?
                    and actor_admin_user_id is not distinct from ?::uuid and assignment_source = ?
                from bodeul.companion_session_assignment_audits where appointment_request_id = ?
                """, Boolean.class, session, manager, direct ? null : actor,
                direct ? "MANAGER" : "ADMIN", appointment)).containsExactly(true);
        if (guide != null) {
            assertThat(owner.queryForObject("""
                    select s.guide_id = g.id and s.guide_revision = g.revision
                        and s.guide_step_contract_version = 1 and s.guide_steps_snapshot = g.steps
                        and s.guide_snapshot_source = 'HOSPITAL_GUIDE_STEP_CODE_V1'
                    from bodeul.companion_sessions s join bodeul.hospital_guides g on g.id = ?
                    where s.id = ?
                    """, Boolean.class, guide, session)).isTrue();
        }
        assertThat(owner.queryForObject("""
                select expected_amount = ? and received_amount = ? and payment_version = 2
                    and confirmed_by_admin_user_id = ?
                from bodeul.appointment_bank_transfer_payments where appointment_request_id = ?
                """, Boolean.class, amount, amount, actor, appointment)).isTrue();
        assertThat(owner.queryForList("""
                select event_type from bodeul.appointment_payment_events where appointment_request_id = ?
                """, String.class, appointment)).containsExactlyInAnyOrder(
                        "CREATED", "DEPOSITOR_UPDATED", "DEPOSIT_CONFIRMED");
        assertThat(owner.queryForList("""
                select operation_id = ? and action = 'UPDATE' and outcome = 'ALLOWED'
                    and actor_admin_role = 'OPERATIONS' and created_at is not null and reason <> ''
                    and metadata ->> 'nextStatus' = 'DEPOSIT_CONFIRMED' and metadata ->> 'amountMatched' = 'true'
                from bodeul.admin_access_audits
                where actor_admin_user_id = ? and resource_type = 'APPOINTMENT_PAYMENT' and resource_id = ?
                """, Boolean.class, confirmation, actor, appointment.toString())).containsExactly(true);
    }

    @Override
    public void close() {
        owner.update("delete from bodeul.guardian_sharing_consent_events where appointment_request_id = ?", appointment);
        owner.update("delete from bodeul.guardian_sharing_consents where appointment_request_id = ?", appointment);
        owner.update("delete from bodeul.appointment_follow_ups where appointment_request_id = ?", appointment);
        owner.update("delete from bodeul.appointment_care_details where appointment_request_id = ?", appointment);
        owner.update("delete from bodeul.companion_session_assignment_audits where appointment_request_id = ?", appointment);
        owner.update("delete from bodeul.companion_sessions where appointment_request_id = ?", appointment);
        if (guide != null) owner.update("delete from bodeul.hospital_guides where id = ?", guide);
        owner.update("delete from bodeul.appointment_payment_events where appointment_request_id = ?", appointment);
        owner.update("delete from bodeul.appointment_bank_transfer_payments where appointment_request_id = ?", appointment);
        owner.update("delete from bodeul.appointment_requests where id = ?", appointment);
        owner.update("""
                delete from bodeul.admin_access_audits
                where actor_admin_user_id = ? and operation_id = ? and resource_id = ?
                """, actor, confirmation, appointment.toString());
        owner.update("delete from bodeul.admin_role_assignments where admin_user_id = ?", actor);
        owner.update("delete from bodeul.app_users where id in (?, ?, ?)", first, second, actor);
    }
}
