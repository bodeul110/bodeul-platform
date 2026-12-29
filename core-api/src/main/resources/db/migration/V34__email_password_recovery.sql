-- 개발 인증은 개별 주소와 사용자의 원문을 남기지 않는다. 실행 계정은 함수만 호출한다.
create table bodeul.email_recovery_requests (
    request_id uuid primary key,
    address_tag bytea not null check (octet_length(address_tag) = 32),
    created_at timestamptz not null default clock_timestamp(),
    attempts smallint not null default 0 check (attempts between 0 and 5),
    closed boolean not null default false,
    code_tag bytea check (octet_length(code_tag) = 32),
    account_tag bytea check (octet_length(account_tag) = 32)
);
alter table bodeul.email_recovery_requests owner to bodeul_migration;
revoke all on table bodeul.email_recovery_requests from public, anon, authenticated, service_role,
    bodeul_core_runtime, bodeul_admin_runtime, bodeul_retention_runtime;

-- 하루 최대 90행이다. 발급 예약에만 짧게 잠금을 잡고 외부 호출 전에 해제한다.
create function bodeul.reserve_email_recovery(p_id uuid, p_address bytea)
returns boolean language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare
    at_time timestamptz;
begin
    perform pg_advisory_xact_lock(3400611);
    at_time := clock_timestamp();
    delete from bodeul.email_recovery_requests where created_at <= at_time - interval '24 hours';
    if (select count(*) from bodeul.email_recovery_requests) >= 90
        or exists (select from bodeul.email_recovery_requests where address_tag = p_address
                   and created_at > at_time - interval '30 seconds')
        or (select count(*) from bodeul.email_recovery_requests where address_tag = p_address
            and created_at > at_time - interval '1 hour') >= 5 then
        return false;
    end if;
    update bodeul.email_recovery_requests set closed = true, code_tag = null, account_tag = null
      where not closed and (address_tag = p_address or created_at <= at_time - interval '3 minutes');
    insert into bodeul.email_recovery_requests(request_id, address_tag, created_at) values (p_id, p_address, at_time);
    return true;
end;
$$;

create function bodeul.activate_email_recovery(p_id uuid, p_code bytea, p_account bytea)
returns void language sql security definer set search_path = pg_catalog, pg_temp as $$
    update bodeul.email_recovery_requests set code_tag = p_code, account_tag = p_account
    where request_id = p_id and not closed and code_tag is null
        and created_at > clock_timestamp() - interval '3 minutes';
$$;

-- 발급되지 않은 주소도 같은 횟수·만료 결과를 돌려준다. 올바른 번호의 동시 요청은 하나만 성공한다.
create function bodeul.consume_email_recovery(p_id uuid, p_address bytea, p_code bytea)
returns text language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare
    item bodeul.email_recovery_requests%rowtype;
    accepted boolean;
    done boolean;
begin
    select * into item from bodeul.email_recovery_requests
      where request_id = p_id and address_tag = p_address for update;
    if not found or item.closed or item.created_at <= clock_timestamp() - interval '3 minutes' then
        return 'expired';
    end if;
    accepted := coalesce(item.code_tag = p_code, false) and item.account_tag is not null;
    done := accepted or item.attempts >= 4;
    update bodeul.email_recovery_requests
       set closed = done, attempts = attempts + 1,
           code_tag = case when not done then code_tag end,
           account_tag = case when not done then account_tag end
     where request_id = p_id;
    if accepted then return encode(item.account_tag, 'hex'); end if;
    return case when done then 'expired' else 'wrong' end;
end;
$$;

alter function bodeul.reserve_email_recovery(uuid, bytea) owner to bodeul_migration;
alter function bodeul.activate_email_recovery(uuid, bytea, bytea) owner to bodeul_migration;
alter function bodeul.consume_email_recovery(uuid, bytea, bytea) owner to bodeul_migration;
revoke all on function bodeul.reserve_email_recovery(uuid, bytea),
    bodeul.activate_email_recovery(uuid, bytea, bytea), bodeul.consume_email_recovery(uuid, bytea, bytea)
    from public, anon, authenticated, service_role, bodeul_admin_runtime, bodeul_retention_runtime;
grant execute on function bodeul.reserve_email_recovery(uuid, bytea),
    bodeul.activate_email_recovery(uuid, bytea, bytea), bodeul.consume_email_recovery(uuid, bytea, bytea)
    to bodeul_core_runtime;
