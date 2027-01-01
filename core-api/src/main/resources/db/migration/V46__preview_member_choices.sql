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

create function bodeul.pending_preview_withdrawals()
returns table (user_id uuid, requested_at timestamptz)
language sql stable security definer set search_path = pg_catalog, pg_temp as $$
    select c.user_id, c.withdrawal_requested_at from bodeul.preview_member_choices c
     where c.withdrawal_requested_at is not null order by c.withdrawal_requested_at, c.user_id
$$;

alter function bodeul.enroll_preview_member_with_choices(text,text,text,text,text,boolean,boolean) owner to bodeul_migration;
alter function bodeul.save_preview_member_choice(uuid,bigint,text,boolean) owner to bodeul_migration;
alter function bodeul.pending_preview_withdrawals() owner to bodeul_migration;
revoke all on function bodeul.enroll_preview_member_with_choices(text,text,text,text,text,boolean,boolean),
    bodeul.save_preview_member_choice(uuid,bigint,text,boolean), bodeul.pending_preview_withdrawals()
    from public, anon, authenticated, service_role, bodeul_core_runtime, bodeul_admin_runtime, bodeul_retention_runtime;
grant execute on function bodeul.enroll_preview_member_with_choices(text,text,text,text,text,boolean,boolean),
    bodeul.save_preview_member_choice(uuid,bigint,text,boolean) to bodeul_core_runtime;
grant execute on function bodeul.pending_preview_withdrawals() to bodeul_admin_runtime;
