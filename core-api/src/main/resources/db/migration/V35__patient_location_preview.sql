-- 한 번의 시작 동의에 최신 지점 하나만 보관하고, 중단 이력에는 좌표를 남기지 않는다.
create table bodeul.patient_location_shares (
    id uuid primary key default gen_random_uuid(),
    session_id uuid not null references bodeul.companion_sessions(id),
    appointment_request_id uuid not null references bodeul.appointment_requests(id),
    consent_id uuid not null references bodeul.guardian_sharing_consents(id),
    consent_version bigint not null,
    started_at timestamptz not null,
    expires_at timestamptz not null,
    last_received_at timestamptz,
    latitude double precision check (latitude between -90 and 90),
    longitude double precision check (longitude between -180 and 180),
    captured_at timestamptz,
    stopped_at timestamptz,
    stop_reason text check (stop_reason in ('STOP', 'EXPIRED', 'CONSENT', 'SESSION', 'APPOINTMENT', 'POLICY')),
    check ((stop_reason is null) = (stopped_at is null)),
    check ((latitude is null and longitude is null and captured_at is null) or
           (latitude is not null and longitude is not null and captured_at is not null
                and last_received_at is not null and stopped_at is null))
);
create unique index ux_patient_location_active on bodeul.patient_location_shares(session_id)
    where stopped_at is null;
create index ix_patient_location_appointment on bodeul.patient_location_shares(appointment_request_id)
    where stopped_at is null;
create index ix_patient_location_rate on bodeul.patient_location_shares(session_id, last_received_at desc);
create index ix_patient_location_expiry on bodeul.patient_location_shares(expires_at)
    where stopped_at is null;
alter table bodeul.patient_location_shares enable row level security;
revoke all on bodeul.patient_location_shares
    from public, anon, authenticated, service_role, bodeul_admin_runtime, bodeul_core_runtime;

-- 원본 동의나 세션이 바뀐 트랜잭션에서 즉시 지운다. 삭제 실패 시 원본 변경도 반영되지 않는다.
create function bodeul.close_patient_location_shares() returns trigger
language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare
    v_appointment uuid;
begin
    if tg_argv[0] = 'APPOINTMENT' then
        v_appointment := old.id;
    elsif tg_argv[0] <> 'POLICY' then
        v_appointment := old.appointment_request_id;
    end if;
    update bodeul.patient_location_shares
    set stopped_at = clock_timestamp(), stop_reason = tg_argv[0],
        latitude = null, longitude = null, captured_at = null
    where stopped_at is null
      and (tg_argv[0] = 'POLICY' or appointment_request_id = v_appointment);
    return new;
end;
$$;
revoke all on function bodeul.close_patient_location_shares()
    from public, anon, authenticated, service_role, bodeul_admin_runtime, bodeul_core_runtime;

create trigger close_patient_location_consent
after update on bodeul.guardian_sharing_consents
for each row execute function bodeul.close_patient_location_shares('CONSENT');

create trigger close_patient_location_policy
after update or delete on bodeul.guardian_sharing_consent_settings
for each row execute function bodeul.close_patient_location_shares('POLICY');

create trigger close_patient_location_session
after update on bodeul.companion_sessions
for each row when (new.current_status not in ('MEETING', 'WAITING', 'IN_TREATMENT', 'PAYMENT')
    or new.care_ended_at is not null or new.canceled_at is not null or new.completed_at is not null
    or new.started_at is null or new.manager_user_id <> old.manager_user_id
    or new.appointment_request_id <> old.appointment_request_id)
execute function bodeul.close_patient_location_shares('SESSION');

create trigger close_patient_location_appointment
after update on bodeul.appointment_requests
for each row when (new.status <> 'IN_PROGRESS' or new.patient_user_id is distinct from old.patient_user_id
    or new.guardian_user_id is distinct from old.guardian_user_id
    or new.manager_user_id is distinct from old.manager_user_id)
execute function bodeul.close_patient_location_shares('APPOINTMENT');

create function bodeul.expire_patient_location_shares() returns void
language sql security definer set search_path = pg_catalog, pg_temp as $$
    update bodeul.patient_location_shares
       set stopped_at = expires_at, stop_reason = 'EXPIRED',
           latitude = null, longitude = null, captured_at = null
     where stopped_at is null and expires_at <= statement_timestamp();
$$;
revoke all on function bodeul.expire_patient_location_shares()
    from public, anon, authenticated, service_role, bodeul_admin_runtime;
grant execute on function bodeul.expire_patient_location_shares() to bodeul_core_runtime;

-- p_actor는 인증된 Core 계정에서만 가져온다. 기기가 보낸 식별자는 공유 회차 구분용이다.
create function bodeul.patient_location_preview(
    p_operation text, p_actor uuid, p_session uuid, p_share uuid,
    p_lat double precision, p_lon double precision, p_captured timestamptz
) returns table (
    decision text, sharing boolean, share_id uuid, latitude double precision,
    longitude double precision, captured_at timestamptz, expires_at timestamptz
)
language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare
    v_role text;
    v_appointment uuid;
    v_consent uuid;
    v_version bigint;
    v_now timestamptz;
    v_share bodeul.patient_location_shares%rowtype;
begin
    decision := 'DENIED';
    sharing := false;
    select u.role into v_role from bodeul.app_users u where u.id = p_actor;
    if v_role is null or v_role not in ('PATIENT','GUARDIAN')
       or p_operation is null or p_operation not in ('READ','START','POINT','STOP')
       or (v_role = 'GUARDIAN' and p_operation <> 'READ') then
        return next;
        return;
    end if;

    -- 이미 종료됐거나 보호자가 철회된 뒤에도 본인은 중단을 반복 요청할 수 있다.
    if p_operation = 'STOP' then
        perform 1 from bodeul.companion_sessions s
            join bodeul.appointment_requests a on a.id = s.appointment_request_id
            where s.id = p_session and a.patient_user_id = p_actor
            for update of s;
        if found then
            update bodeul.patient_location_shares
               set stopped_at = clock_timestamp(), stop_reason = 'STOP',
                   latitude = null, longitude = null, captured_at = null
             where session_id = p_session and stopped_at is null;
            decision := 'OK';
        end if;
        return next;
        return;
    end if;

    -- 종료와 단계 진행이 예약·동행 행을 서로 다른 순서로 잠근다. 위치 확인은
    -- 어느 행이든 사용 중이면 기다리지 않고 확보한 잠금까지 풀어 업무 처리를 우선한다.
    select a.id, c.id, c.version into v_appointment, v_consent, v_version
    from bodeul.appointment_requests a
    join bodeul.companion_sessions s on s.appointment_request_id = a.id
    join bodeul.guardian_sharing_consents c on c.appointment_request_id = a.id
    join bodeul.guardian_sharing_consent_settings cfg on cfg.singleton
    where s.id = p_session and a.status = 'IN_PROGRESS' and a.manager_user_id = s.manager_user_id
      and s.current_status in ('MEETING','WAITING','IN_TREATMENT','PAYMENT')
      and s.started_at is not null and s.care_ended_at is null
      and s.canceled_at is null and s.completed_at is null
      and ((v_role = 'PATIENT' and a.patient_user_id = p_actor)
           or (v_role = 'GUARDIAN' and a.guardian_user_id = p_actor))
      and c.patient_user_id = a.patient_user_id and c.guardian_user_id = a.guardian_user_id
      and c.granted_at <= clock_timestamp() and not c.expiry_finalized
      and c.revoked_at is null and c.policy_version = cfg.policy_version and cfg.location_sharing_enabled
      and c.scopes @> '["APPOINTMENT","LOCATION"]'::jsonb
    for share of a, c, cfg nowait for update of s nowait;
    if not found then
        return next;
        return;
    end if;

    v_now := clock_timestamp();
    update bodeul.patient_location_shares x
       set stopped_at = x.expires_at, stop_reason = 'EXPIRED',
           latitude = null, longitude = null, captured_at = null
     where x.session_id = p_session and x.stopped_at is null and x.expires_at <= v_now;

    select * into v_share from bodeul.patient_location_shares x
        where x.session_id = p_session and x.stopped_at is null
          and x.consent_id = v_consent and x.consent_version = v_version;
    decision := 'OK';
    if p_operation = 'START' and v_share.id is null then
        insert into bodeul.patient_location_shares (
            session_id, appointment_request_id, consent_id, consent_version, started_at, expires_at
        ) values (p_session, v_appointment, v_consent, v_version, v_now, v_now + interval '2 minutes')
        returning * into v_share;
    elsif p_operation = 'POINT' then
        if p_lat is null or p_lon is null or p_lat not between -90 and 90 or p_lon not between -180 and 180
            or p_captured is null or p_captured not between v_now - interval '60 seconds' and v_now + interval '5 seconds'
            or p_captured < v_share.started_at - interval '5 seconds' then
            decision := 'INVALID';
            return next;
            return;
        end if;
        if v_share.id is null or v_share.id is distinct from p_share
            or p_captured <= v_share.captured_at or exists (
                select 1 from bodeul.patient_location_shares x
                where x.session_id = p_session and x.last_received_at > v_now - interval '60 seconds'
            ) then
            decision := 'CONFLICT';
            return next;
            return;
        end if;
        update bodeul.patient_location_shares x
           set latitude = p_lat, longitude = p_lon, captured_at = p_captured,
               last_received_at = v_now, expires_at = v_now + interval '2 minutes'
         where x.id = v_share.id returning * into v_share;
    end if;

    sharing := v_share.id is not null;
    share_id := case when v_role = 'PATIENT' then v_share.id end;
    latitude := v_share.latitude;
    longitude := v_share.longitude;
    captured_at := v_share.captured_at;
    expires_at := v_share.expires_at;
    return next;
exception when lock_not_available then
    decision := 'CONFLICT';
    sharing := false;
    return next;
end;
$$;
revoke all on function bodeul.patient_location_preview(text,uuid,uuid,uuid,double precision,double precision,timestamptz)
    from public, anon, authenticated, service_role, bodeul_admin_runtime;
grant execute on function bodeul.patient_location_preview(text,uuid,uuid,uuid,double precision,double precision,timestamptz)
    to bodeul_core_runtime;

-- 실제 환경 구분은 개발 DB 연결 검증을 끝낸 migration workflow에서만 설정한다.
-- 이 조건은 운영과 일반 로컬 migration에서 항상 거짓이다.
update bodeul.guardian_sharing_consent_settings
set location_sharing_enabled = true, updated_at = now()
where singleton and not location_sharing_enabled
    and current_setting('bodeul.patient_location_preview', true) = 'on';
