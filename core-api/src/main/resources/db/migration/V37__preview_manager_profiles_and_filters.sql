-- 개발 매칭 화면에서 보이는 자기소개만 보관한다. 증빙 원본·연락처·온도는 복제하지 않는다.
create table bodeul.preview_manager_introductions (
    manager_user_id uuid primary key references bodeul.app_users(id) on delete cascade,
    introduction text not null check (char_length(introduction) <= 150),
    version bigint not null check (version > 0),
    updated_at timestamptz not null default now()
);
alter table bodeul.preview_manager_introductions enable row level security;
revoke all on bodeul.preview_manager_introductions
    from public, anon, authenticated, service_role, bodeul_admin_runtime, bodeul_core_runtime, bodeul_retention_runtime;

-- 최초 작성도 버전 0을 한 번만 수락한다. 빈 소개로 바꿔도 버전은 되돌리지 않는다.
create function bodeul.write_preview_manager_intro(p_manager uuid, p_version bigint, p_intro text)
returns boolean language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
begin
    if p_intro is null or char_length(p_intro) > 150 or not exists (
        select 1 from bodeul.app_users where id = p_manager and role = 'MANAGER'
    ) then return false; end if;

    if p_version = 0 then
        insert into bodeul.preview_manager_introductions (manager_user_id, introduction, version)
        values (p_manager, p_intro, 1) on conflict do nothing;
    else
        update bodeul.preview_manager_introductions
           set introduction = p_intro, version = version + 1, updated_at = now()
         where manager_user_id = p_manager and version = p_version;
    end if;
    return found;
end;
$$;

-- 계정·심사 조회가 끝난 뒤에도 같은 담당자인지, 보호자 동의가 유효한지 다시 검사한다.
create function bodeul.read_preview_manager_profile(p_actor uuid, p_appointment uuid, p_manager uuid)
returns table (display_name text, introduction text, completed_count integer, temperature numeric, version bigint)
language sql stable security definer set search_path = pg_catalog, pg_temp as $$
    select case when actor.role = 'GUARDIAN' then '' else manager.name end,
           coalesce(i.introduction, ''),
           case when actor.id = manager.id then history.completed end,
           round(greatest(0, least(99.9, 36.5 + history.completed * 0.1 + history.reviews * 0.2)), 1),
           case when actor.id = manager.id then coalesce(i.version, 0) end
      from bodeul.app_users manager
      join bodeul.app_users actor on actor.id = p_actor
      left join bodeul.preview_manager_introductions i on i.manager_user_id = manager.id
      cross join lateral (
          -- 예약·세션 담당자가 일치하는 완료 건만 센다. 본인 별점은 예약별 최종본 한 건이다.
          select count(*)::integer as completed,
                 coalesce(sum((f.review_kindness + f.review_professionalism + f.review_communication) / 3.0 - 3), 0) as reviews
            from bodeul.companion_sessions s
            join bodeul.appointment_requests a on a.id = s.appointment_request_id
            left join bodeul.appointment_follow_ups f on f.appointment_request_id = a.id
                 and f.review_saved_by_user_id = a.patient_user_id and f.review_saved_at >= s.completed_at
           where s.manager_user_id = manager.id and a.manager_user_id = manager.id
             and a.status = 'COMPLETED' and s.current_status = 'COMPLETED'
             and s.completed_at is not null and s.canceled_at is null
      ) history
     where manager.id = p_manager and manager.role = 'MANAGER'
       and ((p_appointment is null and actor.id = manager.id)
         or exists (
             select 1 from bodeul.appointment_requests a
             join bodeul.companion_sessions s on s.appointment_request_id = a.id
              where a.id = p_appointment and a.manager_user_id = manager.id and s.manager_user_id = manager.id
                and a.status in ('MATCHED', 'IN_PROGRESS', 'COMPLETED')
                and s.canceled_at is null and s.current_status <> 'CANCELED'
                and ((actor.role = 'PATIENT' and a.patient_user_id = actor.id)
                  or (actor.role = 'GUARDIAN' and a.guardian_user_id = actor.id and exists (
                      select 1 from bodeul.guardian_sharing_consents c
                      join bodeul.guardian_sharing_consent_settings cfg on cfg.singleton
                       where c.appointment_request_id = a.id and c.patient_user_id = a.patient_user_id
                         and c.guardian_user_id = actor.id and c.policy_version = cfg.policy_version
                         and c.granted_at <= statement_timestamp() and c.revoked_at is null
                         and (not c.expiry_finalized or c.expires_at > statement_timestamp())
                         and c.scopes @> '["APPOINTMENT"]'::jsonb
                  )))
         ))
$$;

-- 기존 매칭 가능 목록을 좁히기만 한다. 단일 나이 탐색과 부가 정보가 없는 예약은 제외한다.
create function bodeul.filtered_preview_matches(p_manager uuid, p_sex text, p_min_age integer, p_max_age integer)
returns table (appointment_id uuid, version bigint, hospital_name text, appointment_at timestamptz,
               hospital_appointment_at timestamptz)
language sql stable security definer set search_path = pg_catalog, pg_temp as $$
    select m.* from bodeul.manager_match_candidates(p_manager, true) m
      join bodeul.appointment_care_details d on d.appointment_request_id = m.appointment_id
     where num_nonnulls(p_sex, p_min_age, p_max_age) > 0
       and (p_sex is null or d.sex = p_sex)
       and (p_min_age is null or (p_min_age in (10,20,30,40,50,60,70,80) and d.age >= p_min_age))
       and (p_max_age is null or (p_max_age in (9,19,29,39,49,59,69,79) and d.age <= p_max_age))
$$;

revoke all on function bodeul.write_preview_manager_intro(uuid,bigint,text),
    bodeul.read_preview_manager_profile(uuid,uuid,uuid), bodeul.filtered_preview_matches(uuid,text,integer,integer)
    from public, anon, authenticated, service_role, bodeul_admin_runtime, bodeul_retention_runtime;
grant execute on function bodeul.write_preview_manager_intro(uuid,bigint,text),
    bodeul.read_preview_manager_profile(uuid,uuid,uuid), bodeul.filtered_preview_matches(uuid,text,integer,integer)
    to bodeul_core_runtime;
