-- 직접 매칭에는 대리 관리자 계정을 쓰지 않는다. 매니저 본인이 배정 주체다.
alter table bodeul.companion_session_assignment_audits
    add column assignment_source text not null default 'ADMIN',
    alter column actor_admin_user_id drop not null,
    add constraint ck_assignment_actor check (
        (assignment_source = 'ADMIN' and actor_admin_user_id is not null)
        or (assignment_source = 'MANAGER' and actor_admin_user_id is null
            and previous_manager_user_id is null)
    );
comment on table bodeul.companion_session_assignment_audits is '관리자 배정과 매니저 본인 직접 매칭 이력';

-- V20의 관리자 권한 검사는 관리자 배정에 그대로 적용한다. Core에는 이력 쓰기 권한이 없다.
drop trigger companion_assignment_admin_role_guard on bodeul.companion_session_assignment_audits;
create trigger companion_assignment_admin_role_guard
before insert on bodeul.companion_session_assignment_audits
for each row when (new.assignment_source is distinct from 'MANAGER')
execute function bodeul.enforce_assignment_actor_admin_role();

-- 목록과 확정에서 같은 자격 조건을 사용한다. 임의로 입력한 장소·환자 정보는 반환하지 않는다.
create function bodeul.manager_match_offers(p_manager uuid)
returns table (appointment_id uuid, version bigint, hospital_name text,
               appointment_at timestamptz, hospital_appointment_at timestamptz)
language sql stable security invoker set search_path = pg_catalog, pg_temp as $$
    select a.id, a.version, g.hospital_name, a.appointment_at, a.hospital_appointment_at
    from bodeul.appointment_requests a
    join bodeul.hospital_guides g
      on g.hospital_name = a.hospital_name and g.department_name = a.department_name
    where exists (select 1 from bodeul.app_users u where u.id = p_manager and u.role = 'MANAGER')
      and a.status = 'REQUESTED' and a.manager_user_id is null
      and a.patient_user_id is not null
      and p_manager not in (a.patient_user_id, a.requester_user_id)
      and p_manager is distinct from a.guardian_user_id
      and a.appointment_at > statement_timestamp()
      and a.manager_gender_preference_code = 'ANY'
      and g.step_contract_version = 1 and jsonb_array_length(g.steps) > 0
      and ((a.payment_method_code = 'ON_SITE' and a.payment_status_code = 'DEFERRED')
        or (a.payment_method_code in ('CARD', 'EASY_PAY') and a.payment_status_code = 'AUTHORIZED')
        or (a.payment_method_code = 'BANK_TRANSFER' and a.payment_status_code = 'DEPOSIT_CONFIRMED'))
      and not exists (
          select 1 from bodeul.companion_sessions s where s.appointment_request_id = a.id
      )
      and not exists (
          select 1 from bodeul.appointment_requests other
          where other.manager_user_id = p_manager and other.status in ('MATCHED', 'IN_PROGRESS')
            and other.appointment_at < greatest(a.appointment_at + interval '2 hours', a.hospital_appointment_at)
            and a.appointment_at < greatest(other.appointment_at + interval '2 hours', other.hospital_appointment_at)
      )
$$;

alter function bodeul.manager_match_offers(uuid) owner to bodeul_migration;
revoke all on function bodeul.manager_match_offers(uuid)
    from public, anon, authenticated, service_role, bodeul_admin_runtime, bodeul_retention_runtime;
grant execute on function bodeul.manager_match_offers(uuid) to bodeul_core_runtime;

-- 관리자 배정 함수의 실행 권한은 그대로 두고 같은 예약 행에서 두 경로를 직렬화한다.
create function bodeul.claim_manager_match(p_appointment uuid, p_manager uuid, p_version bigint)
returns uuid language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare
    booking bodeul.appointment_requests%rowtype;
    guide bodeul.hospital_guides%rowtype;
    claimed uuid;
begin
    if p_version is null or p_version < 0 then
        raise exception '예약 버전이 필요합니다.' using errcode = '22023';
    end if;
    -- 같은 매니저가 겹치는 두 예약을 동시에 신청하는 경우도 한 번에 하나만 검사한다.
    perform 1 from bodeul.app_users where id = p_manager and role = 'MANAGER' for no key update;
    if not found then
        raise exception '매니저 권한이 필요합니다.' using errcode = '42501';
    end if;
    select * into booking from bodeul.appointment_requests where id = p_appointment for update;
    if not found then
        raise exception '매칭 가능한 예약이 아닙니다.' using errcode = 'P0002';
    end if;

    -- 성공 응답이 유실된 경우에만 동일한 신청 결과를 돌려준다. 관리자 배정을 재사용하지 않는다.
    if booking.status = 'MATCHED' and booking.manager_user_id = p_manager
            and booking.version - 1 = p_version then
        select s.id into claimed
        from bodeul.companion_sessions s
        join bodeul.companion_session_assignment_audits a on a.companion_session_id = s.id
        where s.appointment_request_id = p_appointment and s.manager_user_id = p_manager
          and s.current_status = 'READY' and a.assignment_source = 'MANAGER'
          and a.assigned_manager_user_id = p_manager;
        if found then return claimed; end if;
    end if;
    if booking.manager_user_id is not null and booking.manager_user_id <> p_manager
            and booking.status = 'MATCHED' then
        raise exception '다른 매니저와 매칭되었습니다.' using errcode = 'P0003';
    end if;
    if booking.status <> 'REQUESTED' or booking.manager_user_id is not null then
        raise exception '매칭 가능한 예약이 아닙니다.' using errcode = 'P0002';
    end if;
    if booking.version <> p_version then
        raise exception '예약이 변경되었습니다.' using errcode = '40001';
    end if;

    select * into guide from bodeul.hospital_guides
    where hospital_name = booking.hospital_name and department_name = booking.department_name
    for share;
    if not found or booking.appointment_at <= clock_timestamp() or not exists (
        select 1 from bodeul.manager_match_offers(p_manager) o where o.appointment_id = p_appointment
    ) then
        raise exception '매칭 가능한 예약이 아닙니다.' using errcode = 'P0002';
    end if;

    insert into bodeul.companion_sessions (
        appointment_request_id, manager_user_id, current_status, guide_id, guide_revision,
        guide_step_contract_version, guide_steps_snapshot, guide_snapshot_source
    ) values (
        p_appointment, p_manager, 'READY', guide.id, guide.revision,
        guide.step_contract_version, guide.steps, 'HOSPITAL_GUIDE_STEP_CODE_V1'
    ) returning id into claimed;
    update bodeul.appointment_requests
       set manager_user_id = p_manager, status = 'MATCHED', version = version + 1, updated_at = now()
     where id = p_appointment;
    insert into bodeul.companion_session_assignment_audits (
        appointment_request_id, companion_session_id, assigned_manager_user_id, actor_admin_user_id,
        assignment_source, reason
    ) values (p_appointment, claimed, p_manager, null, 'MANAGER', '매니저 직접 매칭');
    return claimed;
end;
$$;

alter function bodeul.claim_manager_match(uuid, uuid, bigint) owner to bodeul_migration;
revoke all on function bodeul.claim_manager_match(uuid, uuid, bigint)
    from public, anon, authenticated, service_role, bodeul_admin_runtime, bodeul_retention_runtime;
grant execute on function bodeul.claim_manager_match(uuid, uuid, bigint) to bodeul_core_runtime;
