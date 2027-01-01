-- 개발 검수용 도형 축소본이다. 필수 서류, 공개 프로필, 매니저 승인과 연결하지 않는다.
create table if not exists bodeul.preview_qualification_reviews (
    id uuid primary key default gen_random_uuid(),
    manager_user_id uuid not null references bodeul.app_users(id) on delete cascade,
    kind text not null check (kind in ('CARE', 'PRIVATE', 'DEMENTIA')),
    status text not null check (status in ('PENDING', 'APPROVED', 'REJECTED', 'REMOVED')),
    version bigint not null check (version > 0),
    pixels bytea,
    updated_at timestamptz not null default clock_timestamp(),
    unique (manager_user_id, kind),
    check ((status = 'REMOVED' and pixels is null) or
           (status <> 'REMOVED' and pixels is not null and octet_length(pixels) = 32768))
);
alter table bodeul.preview_qualification_reviews enable row level security;
revoke all on table bodeul.preview_qualification_reviews
    from public, anon, authenticated, service_role, bodeul_core_runtime, bodeul_admin_runtime, bodeul_retention_runtime;

-- 앱의 인증 주체 하나만 받아 별도 대상 ID를 지정할 수 없게 한다.
create function bodeul.read_preview_qualifications(p_actor uuid)
returns table(kind text, status text, version bigint, pixels bytea, updated_at timestamptz)
language sql stable security definer set search_path = pg_catalog, pg_temp as $$
    select q.kind, q.status, q.version, coalesce(q.pixels, ''::bytea), q.updated_at
      from bodeul.preview_qualification_reviews q
      join bodeul.app_users u on u.id = q.manager_user_id and u.role = 'MANAGER'
     where q.manager_user_id = p_actor
     order by case q.kind when 'CARE' then 1 when 'PRIVATE' then 2 else 3 end
$$;

create function bodeul.write_preview_qualification(p_actor uuid, p_kind text, p_version bigint, p_pixels bytea)
returns boolean language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
begin
    if p_kind is null or p_kind not in ('CARE', 'PRIVATE', 'DEMENTIA')
        or p_version is null or p_version < 0 or p_version = 9223372036854775807
        or p_pixels is null or octet_length(p_pixels) not in (0, 32768) then
        return false;
    end if;
    perform 1 from bodeul.app_users where id = p_actor and role = 'MANAGER' for share;
    if not found then return false; end if;
    if p_version = 0 then
        if octet_length(p_pixels) = 0 then return false; end if;
        insert into bodeul.preview_qualification_reviews(manager_user_id, kind, status, version, pixels)
        values (p_actor, p_kind, 'PENDING', 1, p_pixels)
        on conflict (manager_user_id, kind) do nothing;
    else
        -- 삭제 후에도 버전을 남겨 지연된 최초 제출이나 기존 심사 결과가 복원되지 않게 한다.
        update bodeul.preview_qualification_reviews
           set pixels = nullif(p_pixels, ''::bytea),
               status = case when octet_length(p_pixels) = 0 then 'REMOVED' else 'PENDING' end,
               version = version + 1, updated_at = clock_timestamp()
         where manager_user_id = p_actor and kind = p_kind and version = p_version
           and (status <> 'REMOVED' or octet_length(p_pixels) > 0);
    end if;
    return found;
end;
$$;

-- 관리자 서버의 인증 주체를 V20 역할에 대조한다. 검토 중 역할 회수를 직렬화한다.
create function bodeul.require_preview_qualification_reviewer(p_admin uuid, p_manager uuid)
returns void language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
begin
    perform 1
      from bodeul.admin_role_assignments a
      join bodeul.app_users u on u.id = a.admin_user_id and u.role = 'ADMIN'
      join bodeul.app_users m on m.id = p_manager and m.role = 'MANAGER'
     where a.admin_user_id = p_admin and a.revoked_at is null
       and a.admin_role in ('SUPER_ADMIN', 'OPERATIONS')
     for share of a, u, m;
    if not found then
        raise exception '선택 항목 검수 권한이 없습니다.' using errcode = '42501';
    end if;
end;
$$;

create function bodeul.inspect_preview_qualification(p_admin uuid, p_manager uuid, p_kind text)
returns table(version bigint, pixels bytea, updated_at timestamptz)
language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare
    item bodeul.preview_qualification_reviews%rowtype;
begin
    perform bodeul.require_preview_qualification_reviewer(p_admin, p_manager);
    select q.* into item from bodeul.preview_qualification_reviews q
     where q.manager_user_id = p_manager and q.kind = p_kind and q.status = 'PENDING' for share;
    if not found then return; end if;
    perform bodeul.record_admin_access_audit(p_admin, 'VIEW', 'PREVIEW_QUALIFICATION', item.id::text,
        'PREVIEW_CHECK', 'ALLOWED', jsonb_build_object('kind', item.kind, 'version', item.version));
    return query select item.version, item.pixels, item.updated_at;
end;
$$;

create function bodeul.review_preview_qualification(p_admin uuid, p_manager uuid, p_kind text,
        p_version bigint, p_status text, p_reason text)
returns boolean language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare
    item_id uuid;
begin
    perform bodeul.require_preview_qualification_reviewer(p_admin, p_manager);
    if p_status is null or p_reason is null or p_version is null or p_version = 9223372036854775807
        or not ((p_status = 'APPROVED' and p_reason = 'CHECKED')
            or (p_status = 'REJECTED' and p_reason in ('UNREADABLE', 'WRONG_KIND'))) then
        return false;
    end if;
    update bodeul.preview_qualification_reviews q
       set status = p_status, version = q.version + 1, updated_at = clock_timestamp()
     where q.manager_user_id = p_manager and q.kind = p_kind and q.version = p_version and q.status = 'PENDING'
       and exists (
           select 1 from bodeul.admin_access_audits a
            where a.resource_type = 'PREVIEW_QUALIFICATION' and a.resource_id = q.id::text
              and a.actor_admin_user_id = p_admin and a.actor_admin_role in ('SUPER_ADMIN', 'OPERATIONS')
              and a.action = 'VIEW' and a.outcome = 'ALLOWED' and a.reason = 'PREVIEW_CHECK'
              and a.metadata = jsonb_build_object('kind', q.kind, 'version', q.version)
       )
     returning q.id into item_id;
    if not found then return false; end if;
    perform bodeul.record_admin_access_audit(p_admin, 'UPDATE', 'PREVIEW_QUALIFICATION', item_id::text,
        p_reason, 'ALLOWED', jsonb_build_object('kind', p_kind, 'version', p_version, 'status', p_status));
    return true;
end;
$$;

revoke all on function bodeul.read_preview_qualifications(uuid),
    bodeul.write_preview_qualification(uuid,text,bigint,bytea),
    bodeul.require_preview_qualification_reviewer(uuid,uuid),
    bodeul.inspect_preview_qualification(uuid,uuid,text),
    bodeul.review_preview_qualification(uuid,uuid,text,bigint,text,text)
    from public, anon, authenticated, service_role, bodeul_core_runtime, bodeul_admin_runtime, bodeul_retention_runtime;
grant execute on function bodeul.read_preview_qualifications(uuid),
    bodeul.write_preview_qualification(uuid,text,bigint,bytea) to bodeul_core_runtime;
grant execute on function bodeul.inspect_preview_qualification(uuid,uuid,text),
    bodeul.review_preview_qualification(uuid,uuid,text,bigint,text,text) to bodeul_admin_runtime;
