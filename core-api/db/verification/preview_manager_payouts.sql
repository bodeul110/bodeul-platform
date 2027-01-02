-- 실제 계좌·승인·지급 없이 대기 / 확인 / 잔액·권한을 검증한다.
begin;
set local plpgsql.check_asserts = on;
do $$
declare
    actor uuid := gen_random_uuid();
    patient uuid := gen_random_uuid();
    other uuid := gen_random_uuid();
    admin_id uuid := gen_random_uuid();
    developer uuid := gen_random_uuid();
    pending uuid;
    booking uuid;
    idx int;
    principal name;
begin
    if current_database() <> 'bodeul_guardian_booking_test' then raise exception '격리 검증 전용입니다.'; end if;
    foreach principal in array array['anon','authenticated','service_role','bodeul_core_runtime',
        'bodeul_admin_runtime','bodeul_retention_runtime'] loop
        assert not has_table_privilege(principal,'bodeul.preview_payout_wallets','SELECT,INSERT,UPDATE,DELETE');
        assert not has_table_privilege(principal,'bodeul.preview_payouts','SELECT,INSERT,UPDATE,DELETE');
        assert has_function_privilege(principal,'bodeul.save_preview_payout(uuid,bigint,text,bigint)','EXECUTE')
            = (principal = 'bodeul_core_runtime');
        assert has_function_privilege(principal,'bodeul.confirm_preview_payout(uuid,uuid,text,bigint)','EXECUTE')
            = (principal = 'bodeul_admin_runtime');
    end loop;
    set local role bodeul_migration;
    insert into bodeul.app_users(id, firebase_uid, role) values
        (actor, actor::text, 'MANAGER'), (patient, patient::text, 'PATIENT'), (other, other::text, 'MANAGER'),
        (admin_id, admin_id::text, 'ADMIN'), (developer, developer::text, 'ADMIN');
    insert into bodeul.admin_role_assignments(admin_user_id,admin_role,grant_reason) values
        (admin_id,'OPERATIONS','V48_TEST'),(developer,'DEVELOPER','V48_TEST');
    insert into bodeul.hospital_guides (hospital_name, department_name, steps, step_contract_version)
        values ('합성 정산 병원', '검증과', '[{"code":"FIRST","order":1,"title":"만남","description":""}]', 1);
    for idx in 1..4 loop
        booking := gen_random_uuid();
        insert into bodeul.appointment_requests(id,patient_user_id,requester_user_id,requester_role,
            hospital_name,department_name,appointment_at,appointment_at_epoch_millis,appointment_date_key,
            mobility_support_code,trip_type_code,manager_gender_preference_code,coupon_code,status,
            payment_method_code,payment_status_code,base_price,final_price,created_at)
        values(booking,patient,patient,'PATIENT','합성 정산 병원','검증과',now()+interval '2 days',
            (extract(epoch from now()+interval '2 days')*1000)::bigint,to_char(now()+interval '2 days','YYYY-MM-DD'),
            'INDEPENDENT','ONE_WAY','ANY','NONE','REQUESTED',
            case when idx=2 then 'BANK_TRANSFER' else 'CARD' end,
            case when idx=3 then 'AUTHORIZED' else 'PREVIEW_MATCHING' end,3000,3000,now());
        if idx = 3 then
            update bodeul.appointment_requests set manager_user_id=actor, status='COMPLETED' where id=booking;
        else
            set local role bodeul_core_runtime;
            perform bodeul.claim_match_with_preview(booking, actor, 0);
            if idx=2 then perform bodeul.confirm_preview_deposit(booking, patient, actor, 1, 3000); end if;
            set local role bodeul_migration;
            if idx<>4 then update bodeul.appointment_requests set status='COMPLETED' where id=booking; end if;
        end if;
    end loop;
    set local role bodeul_core_runtime;
    assert (select revision = 0 from bodeul.read_preview_payout_wallet(actor));
    assert not bodeul.save_preview_payout(patient,0,'BLUE',0);
    assert not bodeul.save_preview_payout(actor,0,'OTHER',0);
    assert not bodeul.save_preview_payout(actor,0,'BLUE',1000);
    assert bodeul.save_preview_payout(actor,0,'BLUE',0);
    assert not bodeul.save_preview_payout(actor,1,'BLUE',1500);
    assert not bodeul.save_preview_payout(actor,1,'GREEN',1000);
    assert not bodeul.save_preview_payout(actor,1,'BLUE',7000);
    assert bodeul.save_preview_payout(actor,1,'BLUE',4000);
    assert not bodeul.save_preview_payout(actor,1,'BLUE',1000);
    assert not bodeul.save_preview_payout(actor,2,'BLUE',3000);
    assert bodeul.save_preview_payout(actor,2,'GREEN',0);
    assert (select bank='GREEN' and request_bank='BLUE' and amount=4000 and confirmed_at is null
              from bodeul.read_preview_payout_wallet(actor));
    assert (select amount is null from bodeul.read_preview_payout_wallet(other));
    set local role bodeul_admin_runtime;
    select request_id into strict pending from bodeul.list_preview_payouts(admin_id,1);
    begin
        perform bodeul.confirm_preview_payout(developer,pending,'BLUE',4000);
        raise exception '개발자 권한 우회';
    exception when insufficient_privilege then null; end;
    assert not bodeul.confirm_preview_payout(admin_id,pending,'GREEN',4000);
    assert not bodeul.confirm_preview_payout(admin_id,pending,'BLUE',3000);
    assert bodeul.confirm_preview_payout(admin_id,pending,'BLUE',4000);
    assert not bodeul.confirm_preview_payout(admin_id,pending,'BLUE',4000);
    assert not exists (select from bodeul.list_preview_payouts(admin_id,1));
    set local role bodeul_core_runtime;
    assert (select revision = 4 and confirmed_at >= requested_at from bodeul.read_preview_payout_wallet(actor));
    assert not bodeul.save_preview_payout(actor,4,'GREEN',3000);
    assert bodeul.save_preview_payout(actor,4,'GREEN',2000);
    assert (select sum(amount) = 6000 and count(confirmed_at) = 1 from bodeul.read_preview_payout_wallet(actor));
    reset role;
    assert (select count(*) = 1 from bodeul.admin_access_audits where resource_id=pending::text
       and resource_type='PREVIEW_PAYOUT' and action='UPDATE' and actor_admin_user_id=admin_id);
end $$;
rollback;
