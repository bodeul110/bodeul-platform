begin;
set local role bodeul_migration;
lock table bodeul.appointment_requests, bodeul.companion_sessions, bodeul.appointment_cancellations
    in access exclusive mode;
do $$
begin
    if exists (select 1 from bodeul.appointment_cancellations)
            or exists (select 1 from bodeul.companion_sessions where appointment_request_id is null) then
        raise exception '취소 이력이나 분리된 동행이 있어 이전 구조로 되돌릴 수 없습니다.';
    end if;
end;
$$;

-- V33의 함수 본문과 실행 권한 경계를 복구한다.
create or replace function bodeul.manager_match_candidates(p_manager uuid, p_include_preview boolean)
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
        or (a.payment_method_code = 'BANK_TRANSFER' and a.payment_status_code = 'DEPOSIT_CONFIRMED')
        or (p_include_preview and a.payment_status_code = 'PREVIEW_MATCHING'
            and a.preview_payment_until > statement_timestamp())
        -- 결제 처리 함수 안에서만 존재하는 중간 상태. V32의 배정·감사·재시도 경로를 공유한다.
        or (a.preview_manager_id = p_manager
            and a.payment_status_code in ('PREVIEW_CARD_SIMULATED', 'PREVIEW_DEPOSIT_SIMULATED')))
      and not exists (
          select 1 from bodeul.companion_sessions s where s.appointment_request_id = a.id
      )
      and not exists (
          select 1 from bodeul.appointment_requests other
          where other.id <> a.id
            and ((other.manager_user_id = p_manager and other.status in ('MATCHED', 'IN_PROGRESS'))
                or (other.preview_manager_id = p_manager and other.status = 'REQUESTED'
                    and other.payment_status_code = 'PREVIEW_DEPOSIT_DUE'
                    and other.preview_payment_until > statement_timestamp()))
            and other.appointment_at < greatest(a.appointment_at + interval '2 hours', a.hospital_appointment_at)
            and a.appointment_at < greatest(other.appointment_at + interval '2 hours', other.hospital_appointment_at)
      )
$$;

create or replace function bodeul.claim_match_with_preview(p_appointment uuid, p_manager uuid, p_version bigint)
returns uuid language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare
    booking bodeul.appointment_requests%rowtype;
begin
    perform 1 from bodeul.app_users where id = p_manager and role = 'MANAGER' for no key update;
    if not found then
        raise exception '매니저 권한이 필요합니다.' using errcode = '42501';
    end if;
    select * into booking from bodeul.appointment_requests where id = p_appointment for update;
    if not found or booking.status <> 'REQUESTED' or left(booking.payment_status_code, 8) <> 'PREVIEW_' then
        return bodeul.claim_manager_match(p_appointment, p_manager, p_version);
    end if;

    if booking.preview_payment_until is null or booking.preview_payment_until <= clock_timestamp() then
        raise exception '매칭 기한이 지났습니다.' using errcode = 'P0002';
    end if;
    if booking.payment_status_code = 'PREVIEW_DEPOSIT_DUE' then
        if booking.preview_manager_id <> p_manager then
            raise exception '다른 매니저와 매칭되었습니다.' using errcode = 'P0003';
        end if;
        if booking.version - 1 = p_version then return null; end if;
    end if;
    if booking.version is distinct from p_version then
        raise exception '예약이 변경되었습니다.' using errcode = '40001';
    end if;
    if booking.payment_status_code <> 'PREVIEW_MATCHING' or not exists (
        select 1 from bodeul.manager_match_candidates(p_manager, true) where appointment_id = p_appointment
    ) then
        raise exception '매칭 가능한 예약이 아닙니다.' using errcode = 'P0002';
    end if;
    if booking.payment_method_code = 'BANK_TRANSFER' then
        update bodeul.appointment_requests
           set payment_status_code = 'PREVIEW_DEPOSIT_DUE', preview_manager_id = p_manager,
               preview_payment_until = least(clock_timestamp() + interval '3 hours', appointment_at),
               version = version + 1, updated_at = now()
         where id = p_appointment;
        return null;
    end if;
    update bodeul.appointment_requests
       set payment_status_code = 'PREVIEW_CARD_SIMULATED', preview_manager_id = p_manager,
           preview_payment_until = null
     where id = p_appointment;
    return bodeul.claim_manager_match(p_appointment, p_manager, p_version);
end;
$$;

drop trigger guard_released_assignment_before_insert on bodeul.companion_sessions;
drop function bodeul.guard_released_assignment();
drop function bodeul.record_patient_cancellation(uuid,uuid,bigint,text,text);
drop function bodeul.release_manager_match(uuid,uuid,bigint,text,text);
drop function bodeul.read_appointment_cancellation(uuid,uuid);
drop table bodeul.appointment_cancellations;
alter table bodeul.companion_sessions
    alter column appointment_request_id set not null,
    drop constraint ck_detached_canceled_assignment;
commit;
