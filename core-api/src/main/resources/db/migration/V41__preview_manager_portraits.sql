-- 검수용 56x56 RGB565 픽셀만 보관한다. 원본 파일, URL, 회원의 비공개 사진, 자격 증빙은 사용하지 않는다.
create table if not exists bodeul.preview_manager_portraits (
    manager_user_id uuid primary key references bodeul.app_users(id) on delete cascade,
    pixels bytea not null check (octet_length(pixels) = 6272)
);
alter table bodeul.preview_manager_portraits enable row level security;
revoke all on bodeul.preview_manager_portraits
    from public, anon, authenticated, service_role, bodeul_admin_runtime, bodeul_core_runtime, bodeul_retention_runtime;

-- V37의 버전 비교를 먼저 통과한 경우에만 같은 트랜잭션에서 함께 바꾼다. 빈 배열은 삭제다.
create function bodeul.write_preview_manager_portrait(p_manager uuid, p_version bigint, p_intro text, p_pixels bytea)
returns boolean language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
begin
    if p_pixels is null or octet_length(p_pixels) not in (0,6272) then return false; end if;
    if not bodeul.write_preview_manager_intro(p_manager, p_version, p_intro) then return false; end if;
    if octet_length(p_pixels) = 0 then
        delete from bodeul.preview_manager_portraits where manager_user_id = p_manager;
    else
        insert into bodeul.preview_manager_portraits(manager_user_id,pixels) values (p_manager,p_pixels)
            on conflict (manager_user_id) do update set pixels = excluded.pixels;
    end if;
    return true;
end;
$$;

-- V37 승인 프로필의 배정·역할·정책·동의 검사를 재사용하고 사진은 실제 진행 중인 배정까지만 노출한다.
create function bodeul.read_preview_manager_portrait(p_actor uuid, p_appointment uuid, p_manager uuid, p_chat boolean)
returns bytea language sql stable security definer set search_path = pg_catalog, pg_temp as $$
    select p.pixels from bodeul.preview_manager_portraits p
     where p.manager_user_id = p_manager and p_chat is not null
       and exists (select 1 from bodeul.read_preview_manager_profile(p_actor,p_appointment,p_manager))
       and ((p_actor = p_manager and p_appointment is null and not p_chat)
         or exists (
            select 1 from bodeul.appointment_requests a
              join bodeul.companion_sessions s on s.appointment_request_id = a.id
             where a.id = p_appointment and a.manager_user_id = p_manager and s.manager_user_id = p_manager
               and a.status in ('MATCHED','IN_PROGRESS') and s.current_status not in ('COMPLETED','CANCELED','CARE_ENDED')
               and s.care_ended_at is null and s.completed_at is null and s.canceled_at is null
               and (a.patient_user_id = p_actor or (a.guardian_user_id = p_actor and (not p_chat or exists (
                    select 1 from bodeul.guardian_sharing_consents c
                    join bodeul.guardian_sharing_consent_settings cfg on cfg.singleton
                     where c.appointment_request_id = a.id and c.patient_user_id = a.patient_user_id
                       and c.guardian_user_id = p_actor and c.policy_version = cfg.policy_version
                       and c.granted_at <= statement_timestamp() and c.revoked_at is null
                       and (not c.expiry_finalized or c.expires_at > statement_timestamp())
                       and c.scopes @> '["APPOINTMENT","CHAT"]'::jsonb
               ))))
         ))
$$;

revoke all on function bodeul.write_preview_manager_portrait(uuid,bigint,text,bytea),
    bodeul.read_preview_manager_portrait(uuid,uuid,uuid,boolean)
    from public, anon, authenticated, service_role, bodeul_admin_runtime, bodeul_retention_runtime;
grant execute on function bodeul.write_preview_manager_portrait(uuid,bigint,text,bytea),
    bodeul.read_preview_manager_portrait(uuid,uuid,uuid,boolean) to bodeul_core_runtime;
