-- 개발 모의 원장. 가상 계좌 코드만 허용하고 실제 지급 정보와 별도 보관한다.
create table bodeul.preview_payout_wallets (
    manager_id uuid primary key references bodeul.app_users(id) on delete cascade,
    revision bigint not null check (revision > 0),
    bank text not null check (bank in ('BLUE','GREEN','ORANGE','PURPLE'))
);
create table bodeul.preview_payouts (
    id uuid primary key default gen_random_uuid(),
    manager_id uuid not null references bodeul.preview_payout_wallets(manager_id) on delete cascade,
    request_revision bigint not null check (request_revision > 1),
    amount bigint not null check (amount >= 1000 and amount % 1000 = 0),
    bank text not null check (bank in ('BLUE','GREEN','ORANGE','PURPLE')),
    requested_at timestamptz not null default clock_timestamp(),
    confirmed_at timestamptz check (confirmed_at >= requested_at),
    unique(manager_id, request_revision)
);
create index preview_payout_pending on bodeul.preview_payouts (requested_at, id) where confirmed_at is null;
alter table bodeul.preview_payout_wallets enable row level security;
alter table bodeul.preview_payouts enable row level security;
revoke all on bodeul.preview_payout_wallets, bodeul.preview_payouts
    from public, anon, authenticated, service_role, bodeul_core_runtime, bodeul_admin_runtime, bodeul_retention_runtime;

create function bodeul.read_preview_payout_wallet(p_manager uuid)
returns table (revision bigint, bank text, amount bigint, request_bank text, requested_at timestamptz, confirmed_at timestamptz)
language sql stable security definer set search_path = pg_catalog, pg_temp as $$
    select coalesce(w.revision, 0), w.bank, p.amount, p.bank, p.requested_at, p.confirmed_at
      from bodeul.app_users u
      left join bodeul.preview_payout_wallets w on w.manager_id = u.id
      left join bodeul.preview_payouts p on p.manager_id = w.manager_id
     where u.id = p_manager and u.role = 'MANAGER'
     order by p.request_revision desc
$$;

-- 0원은 가상 계좌 선택이다. 신청·확인은 매니저별로 직렬화하고 완료 시 다시 차감하지 않는다.
create function bodeul.save_preview_payout(p_manager uuid, p_revision bigint, p_bank text, p_amount bigint)
returns boolean language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare
    current_wallet bodeul.preview_payout_wallets%rowtype;
    earned bigint;
    spent bigint;
    visits int;
    requests int;
begin
    if p_bank is null or p_bank not in ('BLUE','GREEN','ORANGE','PURPLE')
       or p_revision is null or p_revision < 0 or p_revision = 9223372036854775807
       or p_amount is null or p_amount < 0 or p_amount % 1000 <> 0 then return false; end if;
    perform 1 from bodeul.app_users where id = p_manager and role = 'MANAGER' for no key update;
    if not found then return false; end if;
    select * into current_wallet from bodeul.preview_payout_wallets where manager_id = p_manager for update;
    if coalesce(current_wallet.revision, 0) <> p_revision then return false; end if;
    if p_amount > 0 then
        if current_wallet.bank is distinct from p_bank then return false; end if;
        select count(*), coalesce(sum(final_price) filter (where status = 'COMPLETED' and (
                 (payment_method_code = 'CARD' and payment_status_code = 'PREVIEW_CARD_SIMULATED')
              or (payment_method_code = 'BANK_TRANSFER' and payment_status_code = 'PREVIEW_DEPOSIT_SIMULATED'))), 0)
          into visits, earned from (
            select status, payment_method_code, payment_status_code, final_price
              from bodeul.appointment_requests where manager_user_id = p_manager limit 100 for share
          ) locked_visits;
        select count(*), coalesce(sum(amount), 0) into requests, spent
          from bodeul.preview_payouts where manager_id = p_manager;
        if visits >= 100 or requests >= 5000 or earned - spent < p_amount then return false; end if;
        insert into bodeul.preview_payouts(manager_id, request_revision, amount, bank)
        values (p_manager, p_revision + 1, p_amount, p_bank);
    end if;
    insert into bodeul.preview_payout_wallets(manager_id, revision, bank) values (p_manager, p_revision + 1, p_bank)
    on conflict (manager_id) do update set revision = excluded.revision, bank = excluded.bank;
    return true;
end $$;

create function bodeul.list_preview_payouts(p_admin uuid, p_page integer)
returns table (request_id uuid, bank text, amount bigint, requested_at timestamptz, total bigint)
language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
begin
    if p_page is null or p_page not between 1 and 100000 then
        raise exception '검수 목록 조건을 확인해 주세요.' using errcode = '22023';
    end if;
    perform 1 from bodeul.admin_role_assignments a join bodeul.app_users u on u.id = a.admin_user_id
     where u.id = p_admin and u.role = 'ADMIN' and a.revoked_at is null
       and a.admin_role in ('SUPER_ADMIN','OPERATIONS') for share of a,u;
    if not found then raise exception '출금 검수 권한이 없습니다.' using errcode = '42501'; end if;
    perform bodeul.record_admin_access_audit(p_admin, 'VIEW', 'PREVIEW_PAYOUT', 'PENDING',
        'PREVIEW_CHECK', 'ALLOWED', jsonb_build_object('page', p_page));
    return query
    select p.id, p.bank, p.amount, p.requested_at, count(*) over()
      from bodeul.preview_payouts p join bodeul.app_users u on u.id = p.manager_id and u.role = 'MANAGER'
     where p.confirmed_at is null order by p.requested_at, p.id limit 25 offset ((p_page - 1) * 25);
end $$;

create function bodeul.confirm_preview_payout(p_admin uuid, p_request uuid, p_bank text, p_amount bigint)
returns boolean language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare
    target_manager uuid;
begin
    perform 1 from bodeul.admin_role_assignments a join bodeul.app_users u on u.id = a.admin_user_id
     where u.id = p_admin and u.role = 'ADMIN' and a.revoked_at is null
       and a.admin_role in ('SUPER_ADMIN','OPERATIONS') for share of a,u;
    if not found then raise exception '출금 검수 권한이 없습니다.' using errcode = '42501'; end if;
    select p.manager_id into target_manager from bodeul.preview_payouts p
      join bodeul.app_users u on u.id = p.manager_id and u.role = 'MANAGER'
     where p.id = p_request and p.bank = p_bank and p.amount = p_amount and p.confirmed_at is null
     for no key update of u;
    if not found then return false; end if;
    update bodeul.preview_payouts set confirmed_at = clock_timestamp()
     where id = p_request and confirmed_at is null;
    if not found then return false; end if;
    update bodeul.preview_payout_wallets set revision = revision + 1 where manager_id = target_manager;
    perform bodeul.record_admin_access_audit(p_admin, 'UPDATE', 'PREVIEW_PAYOUT', p_request::text,
        'SIMULATION_CONFIRMED', 'ALLOWED', '{}'::jsonb);
    return true;
end $$;

revoke all on function bodeul.read_preview_payout_wallet(uuid),
    bodeul.save_preview_payout(uuid,bigint,text,bigint), bodeul.list_preview_payouts(uuid,integer),
    bodeul.confirm_preview_payout(uuid,uuid,text,bigint)
    from public, anon, authenticated, service_role, bodeul_core_runtime, bodeul_admin_runtime, bodeul_retention_runtime;
grant execute on function bodeul.read_preview_payout_wallet(uuid), bodeul.save_preview_payout(uuid,bigint,text,bigint)
    to bodeul_core_runtime;
grant execute on function bodeul.list_preview_payouts(uuid,integer), bodeul.confirm_preview_payout(uuid,uuid,text,bigint)
    to bodeul_admin_runtime;
