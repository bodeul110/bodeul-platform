-- 개발 검수용으로 확인한 매니저만 등록한다. 앱이 제공한 환자 정보나 이름에서 추론하지 않는다.
create table bodeul.preview_manager_matching_gender (
    manager_user_id uuid primary key references bodeul.app_users(id) on delete cascade,
    gender_code text not null check (gender_code in ('FEMALE', 'MALE'))
);
alter table bodeul.preview_manager_matching_gender owner to bodeul_migration;
alter table bodeul.preview_manager_matching_gender enable row level security;
revoke all on bodeul.preview_manager_matching_gender
    from public, anon, authenticated, service_role, bodeul_core_runtime, bodeul_admin_runtime, bodeul_retention_runtime;

create function bodeul.has_preview_matching_gender(p_gender text)
returns boolean language sql stable security definer set search_path = pg_catalog, pg_temp as $$
    select exists (
        select 1 from bodeul.preview_manager_matching_gender p
        join bodeul.app_users u on u.id = p.manager_user_id and u.role = 'MANAGER'
        where p.gender_code = p_gender
    )
$$;
alter function bodeul.has_preview_matching_gender(text) owner to bodeul_migration;
revoke all on function bodeul.has_preview_matching_gender(text)
    from public, anon, authenticated, service_role, bodeul_admin_runtime, bodeul_retention_runtime;
grant execute on function bodeul.has_preview_matching_gender(text) to bodeul_core_runtime;

-- 카드 즉시 배정, 입금 확정 및 재배정의 최종 수락도 동일한 후보 조건을 거친다.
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
      and (a.manager_gender_preference_code = 'ANY' or (
          a.payment_status_code in ('PREVIEW_MATCHING', 'PREVIEW_CARD_SIMULATED', 'PREVIEW_DEPOSIT_SIMULATED')
          and exists (
              select 1 from bodeul.preview_manager_matching_gender p
               where p.manager_user_id = p_manager and p.gender_code = a.manager_gender_preference_code
          )
      ))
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
