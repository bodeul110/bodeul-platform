-- 공개 선택은 해당 제출본에만 적용한다. 기존 제출·재제출에는 동의를 추정하지 않는다.
alter table bodeul.preview_qualification_reviews
    add column badge_submission_version bigint
        check (badge_submission_version > 0 and badge_submission_version <= version);

create function bodeul.submit_preview_badge(p_actor uuid, p_kind text, p_version bigint, p_pixels bytea)
returns boolean language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
begin
    if p_pixels is null or octet_length(p_pixels) <> 32768 or p_version >= 9223372036854775806 then
        return false;
    end if;
    if not bodeul.write_preview_qualification(p_actor, p_kind, p_version, p_pixels) then
        return false;
    end if;
    update bodeul.preview_qualification_reviews
    set badge_submission_version = version
    where manager_user_id = p_actor and kind = p_kind and status = 'PENDING' and version = p_version + 1;
    if not found then raise exception '선택 자격의 제출 버전이 일치하지 않습니다.'; end if;
    return true;
end;
$$;

-- V37의 담당자·예약·동의 범위를 재사용한다. V42에서 관리자가 승인한 바로 이전 버전만 허용한다.
create function bodeul.read_preview_badged_profile(p_actor uuid, p_appointment uuid, p_manager uuid)
returns table(display_name text, introduction text, completed_count integer, temperature numeric,
              version bigint, badge_kinds text[])
language sql stable security definer set search_path = pg_catalog, pg_temp as $$
    select p.*, array(
        select q.kind from bodeul.preview_qualification_reviews q
        where q.manager_user_id = p_manager and q.status = 'APPROVED'
          and q.badge_submission_version = q.version - 1 and q.pixels is not null
          and q.kind in ('CARE','PRIVATE','DEMENTIA')
          and ((p_actor = p_manager and p_appointment is null) or exists (
              select 1 from bodeul.appointment_requests a
              join bodeul.companion_sessions s on s.appointment_request_id = a.id
              where a.id = p_appointment and a.manager_user_id = p_manager and s.manager_user_id = p_manager
                and a.status in ('MATCHED','IN_PROGRESS') and s.current_status not in ('COMPLETED','CANCELED','CARE_ENDED')
                and s.care_ended_at is null and s.completed_at is null and s.canceled_at is null
          ))
        order by case q.kind when 'CARE' then 1 when 'PRIVATE' then 2 else 3 end
    )
    from bodeul.read_preview_manager_profile(p_actor, p_appointment, p_manager) p
$$;

revoke all on function bodeul.submit_preview_badge(uuid,text,bigint,bytea),
    bodeul.read_preview_badged_profile(uuid,uuid,uuid)
    from public, anon, authenticated, service_role, bodeul_admin_runtime, bodeul_retention_runtime;
grant execute on function bodeul.submit_preview_badge(uuid,text,bigint,bytea),
    bodeul.read_preview_badged_profile(uuid,uuid,uuid) to bodeul_core_runtime;
