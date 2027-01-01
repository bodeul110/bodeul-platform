-- V38까지 적용한 격리 DB에서만 실행한다. 모든 계정·동행·결제는 합성이며 종료 시 되돌린다.
begin;
set local plpgsql.check_asserts = on;
do $$
declare
    patient uuid := gen_random_uuid();
    guardian uuid := gen_random_uuid();
    manager_a uuid := gen_random_uuid();
    manager_b uuid := gen_random_uuid();
    operator_id uuid := gen_random_uuid();
    booking uuid;
    old_session uuid;
    new_session uuid;
    held_message uuid;
    participant uuid;
    expected_version bigint;
    method text;
    paid_status text;
    appointment_time timestamptz := now() + interval '2 days';
    role_name text;
begin
    if current_database() not in ('bodeul_rematch_test', 'bodeul_guardian_booking_test') then
        raise exception '격리된 재배정 검증 DB에서만 실행합니다.';
    end if;

    insert into bodeul.app_users (id, firebase_uid, role) values
        (patient, 'qa-rematch-patient', 'PATIENT'),
        (guardian, 'qa-rematch-guardian', 'GUARDIAN'),
        (manager_a, 'qa-rematch-manager-a', 'MANAGER'),
        (manager_b, 'qa-rematch-manager-b', 'MANAGER'),
        (operator_id, 'qa-rematch-admin', 'ADMIN');
    insert into bodeul.admin_role_assignments (admin_user_id, admin_role, grant_reason)
        values (operator_id, 'OPERATIONS', '재배정 검증');
    insert into bodeul.hospital_guides (hospital_name, department_name, steps, step_contract_version)
        values ('합성 재배정 병원', '신경과', '[{"code":"FIRST","order":1,"title":"만남","description":""}]', 1);

    foreach method in array array['CARD', 'BANK_TRANSFER', 'ON_SITE'] loop
        booking := gen_random_uuid();
        paid_status := case method when 'CARD' then 'PREVIEW_CARD_SIMULATED'
            when 'BANK_TRANSFER' then 'PREVIEW_DEPOSIT_SIMULATED' else 'DEFERRED' end;
        insert into bodeul.appointment_requests (
            id, patient_user_id, guardian_user_id, requester_user_id, requester_role,
            patient_name, hospital_name, department_name, appointment_at, appointment_at_epoch_millis,
            appointment_date_key, mobility_support_code, trip_type_code, manager_gender_preference_code,
            status, payment_method_code, coupon_code, payment_status_code, base_price, final_price, created_at
        ) values (
            booking, patient, guardian, patient, 'PATIENT',
            '검증 환자', '합성 재배정 병원', '신경과', appointment_time,
            (extract(epoch from appointment_time) * 1000)::bigint, to_char(appointment_time, 'YYYY-MM-DD'),
            'INDEPENDENT', 'ONE_WAY', 'ANY', 'REQUESTED', method, 'NONE',
            case when method = 'ON_SITE' then 'DEFERRED' else 'PREVIEW_MATCHING' end, 40000, 40000, now()
        );
        insert into bodeul.guardian_sharing_consents (
            appointment_request_id, patient_user_id, guardian_user_id, scopes, policy_version,
            granted_by_user_id, adult_self_declared_at, granted_at, expires_at
        ) values (booking, patient, guardian, '["APPOINTMENT"]', 'adult-guardian-sharing-v1',
                  patient, now(), now(), now() + interval '3 days');

        -- 관리자 수동 배정과 모의 카드·무통장 직접 매칭을 실제 런타임 역할로 시작한다.
        if method = 'ON_SITE' then
            set local role bodeul_admin_runtime;
            old_session := bodeul.assign_companion_session(booking, manager_a, operator_id, 0, '검증 배정');
        else
            set local role bodeul_core_runtime;
            old_session := bodeul.claim_match_with_preview(booking, manager_a, 0);
            if method = 'BANK_TRANSFER' then
                assert old_session is null;
                old_session := bodeul.confirm_preview_deposit(booking, patient, manager_a, 1, 40000);
            end if;
        end if;
        assert old_session is not null;
        set local role bodeul_core_runtime;
        expected_version := case when method = 'BANK_TRANSFER' then 2 else 1 end;
        assert exists (select from bodeul.appointment_requests where id = booking and status = 'MATCHED'
                       and version = expected_version and payment_status_code = paid_status);

        begin
            perform bodeul.release_manager_match(booking, manager_b, expected_version, 'PERSONAL', '');
            raise exception '배정되지 않은 매니저가 취소했습니다.';
        exception when sqlstate '42501' or sqlstate 'P0002' then null;
        end;
        begin
            perform bodeul.release_manager_match(booking, manager_a, expected_version - 1, 'PERSONAL', '');
            raise exception '이전 버전으로 배정을 취소했습니다.';
        exception when sqlstate '40001' then null;
        end;
        begin
            perform bodeul.release_manager_match(booking, manager_a, expected_version, 'OTHER', '');
            raise exception '기타 사유를 비워 두고 취소했습니다.';
        exception when check_violation then null;
        end;
        begin
            perform bodeul.release_manager_match(booking, manager_a, expected_version, 'OTHER', repeat('가', 101));
            raise exception '100자를 넘는 사유로 취소했습니다.';
        exception when check_violation then null;
        end;

        -- 예약의 상태 갱신이 아직 보이지 않아도 세션이 이미 시작됐으면 반납할 수 없다.
        begin
            update bodeul.companion_sessions set current_status = 'MEETING', started_at = now()
                where id = old_session;
            perform bodeul.release_manager_match(booking, manager_a, expected_version, 'TRANSPORT', '');
            raise exception '만남이 시작된 세션을 취소했습니다.';
        exception when sqlstate 'P0002' then null;
        end;
        if method = 'CARD' then
            -- 각자의 발신 메시지만 세어도 통과하지 않도록 양쪽의 메시지와 보존 중인 첨부를 남긴다.
            reset role;
            insert into bodeul.companion_chat_messages (
                companion_session_id, client_message_id, sender_user_id, sender_role, body, legal_hold_until
            ) values (old_session, gen_random_uuid(), manager_a, 'MANAGER', '이전 안내', now() + interval '1 day')
            returning id into held_message;
            insert into bodeul.companion_chat_messages (
                companion_session_id, client_message_id, sender_user_id, sender_role, body
            ) values (old_session, gen_random_uuid(), patient, 'PATIENT', '확인');
            insert into bodeul.companion_chat_attachments (
                chat_message_id, storage_path, content_type, size_bytes, legal_hold_until
            ) values (held_message, 'qa-rematch/example.png', 'image/png', 42, now() + interval '1 day');
            insert into bodeul.companion_chat_read_receipts (
                companion_session_id, user_id, last_read_message_id, last_read_at
            ) values (old_session, patient, held_message, now());
            set local role bodeul_core_runtime;
        end if;
        perform bodeul.release_manager_match(booking, manager_a, expected_version, 'OTHER', '검증용 일정 변경');
        expected_version := expected_version + 1;
        assert exists (select from bodeul.appointment_requests where id = booking and status = 'REQUESTED'
                       and manager_user_id is null and preview_manager_id is null and version = expected_version
                       and payment_status_code = paid_status and final_price = 40000);
        assert not exists (select from bodeul.companion_sessions s join bodeul.appointment_requests a
                           on a.id = s.appointment_request_id where s.id = old_session);
        assert exists (select from bodeul.companion_sessions where id = old_session
                       and current_status = 'CANCELED' and canceled_at is not null);
        assert exists (select from bodeul.read_appointment_cancellation(booking, patient)
                       where actor_role = 'MANAGER' and reason_code = 'OTHER' and memo is null
                         and canceled_at is not null);
        assert not exists (select from bodeul.read_appointment_cancellation(booking, guardian));
        assert not exists (select from bodeul.read_appointment_cancellation(booking, manager_b));
        reset role;
        assert exists (select from bodeul.appointment_cancellations where appointment_id = booking
                       and actor_id = manager_a and session_id = old_session and memo = '검증용 일정 변경');
        assert exists (select from bodeul.guardian_sharing_consents where appointment_request_id = booking
                       and not expiry_finalized and revoked_at is null and care_ended_at is null);
        set local role bodeul_core_runtime;
        assert not exists (select from bodeul.manager_match_candidates(manager_a, true) where appointment_id = booking);
        assert exists (select from bodeul.manager_match_candidates(manager_b, true) where appointment_id = booking);
        begin
            perform bodeul.claim_match_with_preview(booking, manager_a, expected_version);
            raise exception '취소한 매니저가 같은 예약을 다시 수락했습니다.';
        exception when sqlstate 'P0002' or sqlstate '42501' then null;
        end;

        -- 관리자 경로는 카드에만 별도 재배정을 시도하고 되돌려, 같은 예약의 직접 수락과 비교한다.
        if method = 'CARD' then
            set local role bodeul_admin_runtime;
            begin
                perform bodeul.assign_companion_session(booking, manager_a, operator_id, expected_version, '동일인 재배정');
                raise exception '취소한 매니저가 관리자 수동 배정으로 복귀했습니다.';
            exception when sqlstate 'P0002' then null;
            end;
            begin
                new_session := bodeul.assign_companion_session(booking, manager_b, operator_id, expected_version, '다른 매니저');
                assert new_session is not null and new_session <> old_session;
                assert exists (select from bodeul.appointment_requests where id = booking and status = 'MATCHED'
                               and manager_user_id = manager_b and payment_status_code = paid_status);
                raise exception using errcode = 'U0001';
            exception when sqlstate 'U0001' then null;
            end;
            set local role bodeul_core_runtime;
        end if;

        -- 두 번째 매칭에 재입금이 필요하면 세션이 만들어지지 않는다.
        if method = 'ON_SITE' then
            set local role bodeul_admin_runtime;
            new_session := bodeul.assign_companion_session(booking, manager_b, operator_id, expected_version, '검증 재배정');
            set local role bodeul_core_runtime;
        else
            new_session := bodeul.claim_match_with_preview(booking, manager_b, expected_version);
            assert bodeul.claim_match_with_preview(booking, manager_b, expected_version) = new_session;
        end if;
        expected_version := expected_version + 1;
        assert new_session is not null and new_session <> old_session;
        assert exists (select from bodeul.appointment_requests where id = booking and status = 'MATCHED'
                       and manager_user_id = manager_b and payment_status_code = paid_status
                       and version = expected_version and final_price = 40000);
        assert not exists (select from bodeul.companion_sessions where appointment_request_id = booking
                           and manager_user_id = manager_a);
        assert not exists (select from bodeul.read_appointment_cancellation(booking, manager_b));

        if method = 'CARD' then
            foreach participant in array array[patient, guardian, manager_a] loop
                assert exists (select from bodeul.account_deletion_postgres_inventory(participant)
                               where companion_session_count = case when participant = manager_a then 1 else 2 end
                                 and active_companion_session_count = case when participant = manager_a then 0 else 1 end
                                 and related_chat_message_count = 2 and related_chat_attachment_count = 1
                                 and related_chat_read_receipt_count = 1 and active_legal_hold_count = 2);
            end loop;
            assert exists (select from bodeul.account_deletion_postgres_inventory(manager_b)
                           where companion_session_count = 1 and active_companion_session_count = 1
                             and related_chat_message_count = 0 and related_chat_attachment_count = 0
                             and related_chat_read_receipt_count = 0 and active_legal_hold_count = 0);
        end if;

        -- 실제 환자 취소는 재매칭과 달리 예약과 동행이 함께 끝나며 동의 종료 시각이 확정된다.
        update bodeul.appointment_requests set status = 'CANCELED', version = version + 1, updated_at = now()
            where id = booking and version = expected_version;
        update bodeul.companion_sessions set current_status = 'CANCELED', canceled_at = now(),
            version = version + 1, updated_at = now() where id = new_session;
        perform bodeul.record_patient_cancellation(booking, patient, expected_version, 'OTHER', '검증용 예약 취소');
        assert exists (select from bodeul.read_appointment_cancellation(booking, patient)
                       where actor_role = 'PATIENT' and reason_code = 'OTHER'
                         and memo = '검증용 예약 취소' and canceled_at is not null);
        assert not exists (select from bodeul.read_appointment_cancellation(booking, manager_a)
                           where actor_role = 'PATIENT');
        assert exists (select from bodeul.read_appointment_cancellation(booking, manager_b)
                       where actor_role = 'PATIENT' and reason_code = 'OTHER' and memo is null);
        assert not exists (select from bodeul.read_appointment_cancellation(booking, guardian));
        reset role;
        assert exists (select from bodeul.guardian_sharing_consents where appointment_request_id = booking
                       and expiry_finalized and care_ended_at is not null);
    end loop;

    foreach role_name in array array['anon', 'authenticated', 'service_role', 'bodeul_admin_runtime',
                                      'bodeul_retention_runtime', 'bodeul_core_runtime'] loop
        assert not has_table_privilege(role_name, 'bodeul.appointment_cancellations', 'select,insert,update,delete');
        assert has_function_privilege(role_name, 'bodeul.release_manager_match(uuid,uuid,bigint,text,text)',
                                      'execute') = (role_name = 'bodeul_core_runtime');
        assert has_function_privilege(role_name, 'bodeul.record_patient_cancellation(uuid,uuid,bigint,text,text)',
                                      'execute') = (role_name = 'bodeul_core_runtime');
        assert has_function_privilege(role_name, 'bodeul.read_appointment_cancellation(uuid,uuid)',
                                      'execute') = (role_name = 'bodeul_core_runtime');
    end loop;
end;
$$;
rollback;
