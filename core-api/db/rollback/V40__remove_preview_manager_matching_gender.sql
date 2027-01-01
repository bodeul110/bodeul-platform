-- 성별을 요청한 미완료 예약과 검수용 설정을 먼저 확인한다.
begin;
do $$
begin
    if exists (select 1 from bodeul.appointment_requests
                where status in ('REQUESTED', 'MATCHED') and manager_gender_preference_code <> 'ANY'
                  and payment_status_code like 'PREVIEW%')
        or exists (select 1 from bodeul.preview_manager_matching_gender) then
        raise exception '성별 지정 검수 예약과 매니저 설정을 먼저 정리해 주세요.';
    end if;
end $$;
create or replace function bodeul.manager_match_candidates(p_manager uuid, p_include_preview boolean)
returns table (appointment_id uuid, version bigint, hospital_name text,
               appointment_at timestamptz, hospital_appointment_at timestamptz)
language sql stable security definer set search_path = pg_catalog, pg_temp as $$
    select a.id, a.version, g.hospital_name, a.appointment_at, a.hospital_appointment_at
    from bodeul.appointment_requests a
    join bodeul.hospital_guides g
      on g.hospital_name = a.hospital_name and g.department_name = a.department_name
    where exists (select 1 from bodeul.app_users u where u.id = p_manager and u.role = 'MANAGER')
      and not exists (
          select 1 from bodeul.appointment_cancellations c
           where c.appointment_id = a.id and c.actor_role = 'MANAGER' and c.actor_id = p_manager
      )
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
        or (p_include_preview and a.preview_manager_id is null
            and a.payment_status_code in ('PREVIEW_CARD_SIMULATED', 'PREVIEW_DEPOSIT_SIMULATED')
            and exists (select 1 from bodeul.appointment_cancellations c
                         where c.appointment_id = a.id and c.actor_role = 'MANAGER'))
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

drop function bodeul.has_preview_matching_gender(text);
drop table bodeul.preview_manager_matching_gender;
commit;
