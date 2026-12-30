-- 보호자 연결과 동행이 모두 합성인 격리 DB에서만 실행한다.
begin;
do $$
declare
    patient uuid := gen_random_uuid();
    guardian uuid := gen_random_uuid();
    stranger uuid := gen_random_uuid();
    manager uuid := gen_random_uuid();
    booking uuid := gen_random_uuid();
    session_id uuid := gen_random_uuid();
    current_share uuid;
    first_share uuid;
    row record;
    role_name text;
begin
    if current_database() <> 'bodeul_patient_location_test' then
        raise exception '격리 DB에서만 실행합니다.';
    end if;
    foreach role_name in array array['anon','authenticated','service_role','bodeul_admin_runtime','bodeul_core_runtime'] loop
        assert not has_table_privilege(role_name, 'bodeul.patient_location_shares', 'select,insert,update,delete');
        assert has_function_privilege(role_name,
            'bodeul.patient_location_preview(text,uuid,uuid,uuid,double precision,double precision,timestamptz)',
            'execute') = (role_name = 'bodeul_core_runtime');
    end loop;
    insert into bodeul.app_users(id, firebase_uid, role) values
      (patient, 'patient', 'PATIENT'), (guardian, 'guardian', 'GUARDIAN'),
      (stranger, 'stranger', 'GUARDIAN'), (manager, 'manager', 'MANAGER');
    insert into bodeul.appointment_requests(id, patient_user_id, guardian_user_id, manager_user_id,
          requester_user_id,requester_role,patient_name,hospital_name,department_name,appointment_at,
          appointment_at_epoch_millis,appointment_date_key,mobility_support_code,trip_type_code,
          manager_gender_preference_code,status,payment_method_code,coupon_code,payment_status_code,created_at)
    values(booking,patient,guardian,manager,patient,'PATIENT','검증 환자','합성 병원','검증과',now(),
           1800000000000,'2026-12-09','INDEPENDENT','ONE_WAY','ANY','IN_PROGRESS','CARD','NONE','AUTHORIZED',now());
    insert into bodeul.companion_sessions(id,appointment_request_id,manager_user_id,current_status)
    values(session_id,booking,manager,'READY');
    insert into bodeul.guardian_sharing_consents(appointment_request_id,patient_user_id,guardian_user_id,
          scopes,policy_version,granted_by_user_id,adult_self_declared_at,granted_at,expires_at)
    values(booking,patient,guardian,'["APPOINTMENT","LOCATION"]','adult-guardian-sharing-v1',
           patient,now(),now(),now()+interval '1 day');

    set local role bodeul_core_runtime;
    assert (select decision from bodeul.patient_location_preview('START',patient,session_id,null,null,null,null)) = 'DENIED';
    reset role;
    update bodeul.companion_sessions set current_status='MEETING', started_at=now(), current_step_order=1 where id=session_id;
    begin
        update bodeul.guardian_sharing_consents set scopes='["APPOINTMENT"]',version=version+1
         where appointment_request_id=booking;
        assert (select decision from bodeul.patient_location_preview('START',patient,session_id,null,null,null,null)) = 'DENIED';
        raise exception using errcode='U0001';
    exception when sqlstate 'U0001' then null;
    end;
    set local role bodeul_core_runtime;
    assert not (select sharing from bodeul.patient_location_preview('READ',guardian,session_id,null,null,null,null));
    assert (select decision from bodeul.patient_location_preview('START',guardian,session_id,null,null,null,null)) = 'DENIED';
    assert (select decision from bodeul.patient_location_preview('POINT',patient,session_id,gen_random_uuid(),0,0,clock_timestamp())) = 'CONFLICT';
    select share_id into first_share from bodeul.patient_location_preview('START',patient,session_id,null,null,null,null);
    assert first_share is not null;
    assert (select decision from bodeul.patient_location_preview('POINT',patient,session_id,first_share,91,0,clock_timestamp())) = 'INVALID';
    assert (select decision from bodeul.patient_location_preview('POINT',patient,session_id,first_share,0,0,now()-interval '2 minutes')) = 'INVALID';
    assert (select decision from bodeul.patient_location_preview('POINT',patient,session_id,first_share,1,2,clock_timestamp())) = 'OK';
    assert (select decision from bodeul.patient_location_preview('POINT',patient,session_id,first_share,3,4,clock_timestamp())) = 'CONFLICT';
    select * into row from bodeul.patient_location_preview('READ',guardian,session_id,null,null,null,null);
    assert row.sharing and row.latitude=1 and row.longitude=2 and row.share_id is null and row.expires_at > now();
    assert (select decision from bodeul.patient_location_preview('READ',stranger,session_id,null,null,null,null)) = 'DENIED';
    assert (select decision from bodeul.patient_location_preview('READ',manager,session_id,null,null,null,null)) = 'DENIED';
    assert (select decision from bodeul.patient_location_preview('STOP',guardian,session_id,null,null,null,null)) = 'DENIED';
    assert (select decision from bodeul.patient_location_preview('STOP',patient,session_id,null,null,null,null)) = 'OK';
    assert not (select sharing from bodeul.patient_location_preview('READ',guardian,session_id,null,null,null,null));
    select share_id into current_share from bodeul.patient_location_preview('START',patient,session_id,null,null,null,null);
    assert current_share <> first_share;
    assert (select decision from bodeul.patient_location_preview('POINT',patient,session_id,current_share,3,4,clock_timestamp())) = 'CONFLICT';
    reset role;
    assert not exists (select from bodeul.patient_location_shares where latitude is not null);
    update bodeul.patient_location_shares set last_received_at = now()-interval '61 seconds';
    set local role bodeul_core_runtime;
    assert (select decision from bodeul.patient_location_preview('POINT',patient,session_id,first_share,3,4,clock_timestamp())) = 'CONFLICT';
    assert (select decision from bodeul.patient_location_preview('POINT',patient,session_id,current_share,3,4,clock_timestamp())) = 'OK';
    reset role;

    -- 만료 작업이 지연돼도 읽지 못하며 늦게 도착한 좌표로 재개되지 않는다.
    update bodeul.patient_location_shares set expires_at = now()-interval '1 minute' where id=current_share;
    set local role bodeul_core_runtime;
    assert not (select sharing from bodeul.patient_location_preview('READ',guardian,session_id,null,null,null,null));
    assert (select decision from bodeul.patient_location_preview('POINT',patient,session_id,current_share,3,4,clock_timestamp())) = 'CONFLICT';
    reset role;
    assert not exists (select from bodeul.patient_location_shares where latitude is not null);
    update bodeul.patient_location_shares set last_received_at = now()-interval '61 seconds';
    select share_id into current_share from bodeul.patient_location_preview('START',patient,session_id,null,null,null,null);
    assert (select decision from bodeul.patient_location_preview('POINT',patient,session_id,current_share,3,4,clock_timestamp())) = 'OK';

    -- 동일한 합성 상태에서 철회와 동행 종료를 각각 검증한다.
    begin
        update bodeul.guardian_sharing_consent_settings set location_sharing_enabled=false where singleton;
        assert not exists (select from bodeul.patient_location_shares where latitude is not null);
        assert (select decision from bodeul.patient_location_preview('START',patient,session_id,null,null,null,null)) = 'DENIED';
        raise exception using errcode='U0001';
    exception when sqlstate 'U0001' then null;
    end;
    begin
        update bodeul.patient_location_shares set expires_at=now()-interval '1 minute' where id=current_share;
        perform bodeul.expire_patient_location_shares();
        assert not exists (select from bodeul.patient_location_shares where latitude is not null);
        raise exception using errcode='U0001';
    exception when sqlstate 'U0001' then null;
    end;
    begin
        update bodeul.guardian_sharing_consents set revoked_at=now(),revoked_by_user_id=patient,
            version=version+1,updated_at=now() where appointment_request_id=booking;
        assert not exists (select from bodeul.patient_location_shares where latitude is not null);
        assert (select decision from bodeul.patient_location_preview('READ',guardian,session_id,null,null,null,null)) = 'DENIED';
        raise exception using errcode='U0001';
    exception when sqlstate 'U0001' then null;
    end;
    begin
        update bodeul.appointment_requests set status='CANCELED' where id=booking;
        assert not exists (select from bodeul.patient_location_shares where latitude is not null);
        raise exception using errcode='U0001';
    exception when sqlstate 'U0001' then null;
    end;
    update bodeul.companion_sessions set current_status='CARE_ENDED',care_ended_at=now() where id=session_id;
    assert not exists (select from bodeul.patient_location_shares where latitude is not null);
    assert (select decision from bodeul.patient_location_preview('READ',guardian,session_id,null,null,null,null)) = 'DENIED';
end;
$$;
rollback;
