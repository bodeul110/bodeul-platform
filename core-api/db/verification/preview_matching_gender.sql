-- V40 격리 DB 검증. 권한 없는 주체가 자신을 매칭 조건에 추가할 수 없어야 한다.
begin;
set local plpgsql.check_asserts = on;
do $$
declare
    patient uuid := gen_random_uuid();
    guardian uuid := gen_random_uuid();
    manager_a uuid := gen_random_uuid();
    manager_b uuid := gen_random_uuid();
    booking uuid;
    old_session uuid;
    method text;
    appointment_time timestamptz := now() + interval '2 days';
begin
    if current_database() <> 'bodeul_guardian_booking_test' then
        raise exception '격리 DB에서만 실행합니다.';
    end if;
    insert into bodeul.app_users (id, firebase_uid, role) values
        (patient, 'qa-gender-patient', 'PATIENT'),
        (guardian, 'qa-gender-guardian', 'GUARDIAN'),
        (manager_a, 'qa-gender-manager-a', 'MANAGER'),
        (manager_b, 'qa-gender-manager-b', 'MANAGER');
    insert into bodeul.hospital_guides (hospital_name, department_name, steps, step_contract_version)
        values ('합성 조건 병원', '신경과', '[{"code":"FIRST","order":1,"title":"만남","description":""}]', 1);
    assert not bodeul.has_preview_matching_gender('FEMALE');
    insert into bodeul.preview_manager_matching_gender values (manager_a, 'FEMALE'), (manager_b, 'MALE');

    foreach method in array array['CARD', 'BANK_TRANSFER', 'ON_SITE'] loop
        booking := gen_random_uuid();
        insert into bodeul.appointment_requests (
            id, patient_user_id, guardian_user_id, requester_user_id, requester_role,
            patient_name, hospital_name, department_name, appointment_at, appointment_at_epoch_millis,
            appointment_date_key, mobility_support_code, trip_type_code, manager_gender_preference_code,
            status, payment_method_code, coupon_code, payment_status_code, base_price, final_price, created_at
        ) values (
            booking, patient, guardian, patient, 'PATIENT',
            '검증 환자', '합성 조건 병원', '신경과', appointment_time,
            (extract(epoch from appointment_time) * 1000)::bigint, to_char(appointment_time, 'YYYY-MM-DD'),
            'INDEPENDENT', 'ONE_WAY', 'FEMALE', 'REQUESTED', method, 'NONE',
            case when method = 'ON_SITE' then 'DEFERRED' else 'PREVIEW_MATCHING' end, 40000, 40000, now()
        );

        set local role bodeul_core_runtime;
        assert bodeul.has_preview_matching_gender('FEMALE');
        assert not has_table_privilege(current_user, 'bodeul.preview_manager_matching_gender', 'SELECT,UPDATE,INSERT,DELETE');
        assert not exists (select from bodeul.manager_match_candidates(manager_b, true) where appointment_id = booking);
        begin
            perform bodeul.claim_match_with_preview(booking, manager_b, 0);
            raise exception '조건 불일치 매니저가 수락했습니다.';
        exception when sqlstate 'P0002' then null;
        end;
        if method = 'ON_SITE' then
            assert not exists (select from bodeul.manager_match_candidates(manager_a, true) where appointment_id = booking);
        else
            assert exists (select from bodeul.manager_match_candidates(manager_a, true) where appointment_id = booking);
            old_session := bodeul.claim_match_with_preview(booking, manager_a, 0);
            if method = 'BANK_TRANSFER' then
                assert old_session is null;
                old_session := bodeul.confirm_preview_deposit(booking, patient, manager_a, 1, 40000);
            end if;
            assert old_session is not null;
            perform bodeul.release_manager_match(booking, manager_a, case when method = 'CARD' then 1 else 2 end, 'PERSONAL', '');
            assert not exists (select from bodeul.manager_match_candidates(manager_b, true) where appointment_id = booking);
            reset role;
            update bodeul.preview_manager_matching_gender set gender_code = 'FEMALE' where manager_user_id = manager_b;
            set local role bodeul_core_runtime;
            assert exists (select from bodeul.manager_match_candidates(manager_b, true) where appointment_id = booking);
            assert not exists (select from bodeul.manager_match_candidates(manager_a, true) where appointment_id = booking);
            reset role;
            update bodeul.preview_manager_matching_gender set gender_code = 'MALE' where manager_user_id = manager_b;
        end if;
        reset role;
        appointment_time := appointment_time + interval '1 day';
    end loop;
end $$;
rollback;
