-- 검수용 현재 선택만 보관한다. 서비스 탈퇴 실행·신분 확인·법적 동의 원장이 아니다.
create table bodeul.preview_member_choices (
    user_id uuid primary key references bodeul.app_users(id) on delete cascade,
    revision bigint not null check (revision > 0),
    optional_collection boolean not null,
    promotions boolean not null,
    withdrawal_requested_at timestamptz,
    recorded_at timestamptz not null default statement_timestamp(),
    check (withdrawal_requested_at is null or (not optional_collection and not promotions))
);
alter table bodeul.preview_member_choices owner to bodeul_migration;
alter table bodeul.preview_member_choices enable row level security;
revoke all on bodeul.preview_member_choices from public, anon, authenticated, service_role,
    bodeul_core_runtime, bodeul_admin_runtime, bodeul_retention_runtime;
grant select on bodeul.preview_member_choices to bodeul_core_runtime;
create policy own_choices_server on bodeul.preview_member_choices for select to bodeul_core_runtime using (true);

-- 이메일 검증이 끝나고 처음 연결한 계정에만 가입 시 선택을 반영한다. 재연결로 철회를 되돌리지 않는다.
create function bodeul.enroll_preview_member_with_choices(
    p_uid text, p_role text, p_name text, p_email text, p_phone text, p_collection boolean, p_promotions boolean
) returns boolean language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
begin
    if exists (select from bodeul.app_users where firebase_uid = p_uid) then
        return bodeul.enroll_new_member(p_uid, p_role, p_name, p_email, p_phone);
    end if;
    if not bodeul.enroll_new_member(p_uid, p_role, p_name, p_email, p_phone) then return false; end if;
    insert into bodeul.preview_member_choices (user_id, revision, optional_collection, promotions)
    select id, 1, p_collection, p_promotions from bodeul.app_users where firebase_uid = p_uid and role = p_role
    on conflict (user_id) do nothing;
    return true;
end $$;

create function bodeul.save_preview_member_choice(p_user uuid, p_revision bigint, p_field text, p_enabled boolean)
returns boolean language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare
    previous bodeul.preview_member_choices%rowtype;
begin
    if p_enabled is null or p_field is null or p_field not in ('collection','promotions','withdrawal')
            or p_revision is null or p_revision < 0 then return false; end if;
    perform 1 from bodeul.app_users where id=p_user and role in ('PATIENT','GUARDIAN','MANAGER') for no key update;
    if not found then return false; end if;
    select * into previous from bodeul.preview_member_choices where user_id=p_user for update;
    if coalesce(previous.revision, 0) <> p_revision then return false; end if;
    if p_field = 'withdrawal' then
        if p_enabled = (previous.withdrawal_requested_at is not null) then return false; end if;
        previous.withdrawal_requested_at := case when p_enabled then statement_timestamp() end;
        previous.promotions := false;
        previous.optional_collection := false;
    elsif previous.withdrawal_requested_at is not null then
        return false;
    elsif p_field = 'collection' then
        previous.optional_collection := p_enabled;
    else
        previous.promotions := p_enabled;
    end if;
    insert into bodeul.preview_member_choices(user_id, revision, optional_collection, promotions, withdrawal_requested_at)
    values (p_user, p_revision+1, coalesce(previous.optional_collection,false),
            coalesce(previous.promotions,false), previous.withdrawal_requested_at)
    on conflict(user_id) do update set revision=excluded.revision, optional_collection=excluded.optional_collection,
        promotions=excluded.promotions, withdrawal_requested_at=excluded.withdrawal_requested_at,
        recorded_at=statement_timestamp()
    where bodeul.preview_member_choices.revision=p_revision;
    return found;
end $$;

-- 목록은 익명 키·유형·시각만 전달한다. 검토용 이미지는 V42의 단건 열람과 감사 경로에만 둔다.
create function bodeul.list_preview_member_requests(p_admin uuid, p_queue text, p_page int)
returns table (member_key text, member_role text, kind text, version bigint, submitted_at timestamptz, total bigint)
language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
begin
    if p_queue is null or p_queue not in ('QUALIFICATION','WITHDRAWAL') or p_page is null
            or p_page not between 1 and 100000 then
        raise exception '검수 목록 조건을 확인해 주세요.' using errcode = '22023';
    end if;
    perform 1 from bodeul.admin_role_assignments a join bodeul.app_users u on u.id=a.admin_user_id
     where u.id=p_admin and u.role='ADMIN' and a.revoked_at is null
       and a.admin_role in ('SUPER_ADMIN','OPERATIONS') for share of a,u;
    if not found then raise exception '검수 목록 조회 권한이 없습니다.' using errcode = '42501'; end if;
    perform bodeul.record_admin_access_audit(p_admin, 'VIEW', 'PREVIEW_MEMBER_REQUESTS', p_queue,
        'PREVIEW_CHECK', 'ALLOWED', jsonb_build_object('page', p_page));
    return query
    with pending as (
        select q.manager_user_id as user_id, q.kind, q.version, q.updated_at
          from bodeul.preview_qualification_reviews q
         where p_queue='QUALIFICATION' and q.status='PENDING'
        union all
        select c.user_id, 'WITHDRAWAL', c.revision, c.withdrawal_requested_at
          from bodeul.preview_member_choices c
         where p_queue='WITHDRAWAL' and c.withdrawal_requested_at is not null
    )
    select encode(sha256(convert_to('bodeul-member:' || u.firebase_uid, 'UTF8')), 'hex'),
           u.role::text, r.kind, r.version, r.updated_at, count(*) over()
      from pending r join bodeul.app_users u on u.id=r.user_id
     where u.role in ('PATIENT','GUARDIAN','MANAGER')
       and (r.kind='WITHDRAWAL' or u.role='MANAGER')
     order by r.updated_at, u.id, r.kind limit 25 offset ((p_page-1)*25);
end $$;

-- 목록을 연 후 교체된 자료가 새 버전 열람으로 기록되지 않도록 먼저 같은 행을 잠근다.
create function bodeul.inspect_pending_qualification(p_admin uuid, p_member_key text, p_kind text, p_version bigint)
returns bytea language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare
    manager_id uuid;
    image bytea;
begin
    select u.id into manager_id from bodeul.app_users u where u.role = 'MANAGER'
        and encode(sha256(convert_to('bodeul-member:' || u.firebase_uid, 'UTF8')), 'hex') = p_member_key;
    if not found then return null; end if;
    perform bodeul.require_preview_qualification_reviewer(p_admin, manager_id);
    perform 1 from bodeul.preview_qualification_reviews q where q.manager_user_id = manager_id
        and q.kind = p_kind and q.version = p_version and q.status = 'PENDING' for share;
    if not found then return null; end if;
    select q.pixels into image from bodeul.inspect_preview_qualification(p_admin, manager_id, p_kind) q;
    return image;
end $$;

alter function bodeul.inspect_pending_qualification(uuid,text,text,bigint) owner to bodeul_migration;
alter function bodeul.enroll_preview_member_with_choices(text,text,text,text,text,boolean,boolean) owner to bodeul_migration;
alter function bodeul.save_preview_member_choice(uuid,bigint,text,boolean) owner to bodeul_migration;
alter function bodeul.list_preview_member_requests(uuid,text,int) owner to bodeul_migration;
revoke all on function bodeul.inspect_pending_qualification(uuid,text,text,bigint),
    bodeul.enroll_preview_member_with_choices(text,text,text,text,text,boolean,boolean),
    bodeul.save_preview_member_choice(uuid,bigint,text,boolean), bodeul.list_preview_member_requests(uuid,text,int)
    from public, anon, authenticated, service_role, bodeul_core_runtime, bodeul_admin_runtime, bodeul_retention_runtime;
grant execute on function bodeul.enroll_preview_member_with_choices(text,text,text,text,text,boolean,boolean),
    bodeul.save_preview_member_choice(uuid,bigint,text,boolean) to bodeul_core_runtime;
grant execute on function bodeul.list_preview_member_requests(uuid,text,int),
    bodeul.inspect_pending_qualification(uuid,text,text,bigint) to bodeul_admin_runtime;

-- 탈퇴 전 본인 관련 항목의 건수만 돌려준다. 동의로 연결된 다른 사용자의 정보는 제외한다.
create function bodeul.preview_member_inventory(p_user uuid)
returns table (choice_count bigint, care_count bigint, cancellation_count bigint,
               introduction_count bigint, gender_count bigint, portrait_count bigint,
               qualification_count bigint, qualification_image_count bigint)
language sql stable security definer set search_path = pg_catalog, pg_temp as $$
    select (select count(*) from bodeul.preview_member_choices where user_id = p_user),
           (select count(*) from bodeul.appointment_care_details d
               join bodeul.appointment_requests a on a.id = d.appointment_request_id
               where a.patient_user_id = p_user or a.requester_user_id = p_user),
           (select count(*) from bodeul.appointment_cancellations where actor_id = p_user),
           (select count(*) from bodeul.preview_manager_introductions where manager_user_id = p_user),
           (select count(*) from bodeul.preview_manager_matching_gender where manager_user_id = p_user),
           (select count(*) from bodeul.preview_manager_portraits where manager_user_id = p_user),
           count(*), count(q.pixels)
    from bodeul.preview_qualification_reviews q where q.manager_user_id = p_user
$$;
alter function bodeul.preview_member_inventory(uuid) owner to bodeul_migration;
revoke all on function bodeul.preview_member_inventory(uuid) from public, anon, authenticated,
    service_role, bodeul_core_runtime, bodeul_admin_runtime, bodeul_retention_runtime;
grant execute on function bodeul.preview_member_inventory(uuid) to bodeul_core_runtime;
