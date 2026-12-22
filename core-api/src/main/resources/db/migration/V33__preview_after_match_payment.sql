-- 모의 결제는 환자 본인의 신규 예약에만 사용한다. 기존 입금 원장·환불 이벤트와 분리한다.
alter table bodeul.appointment_requests
    drop constraint ck_appointment_requests_payment_status,
    drop constraint ck_appointment_requests_payment_contract,
    add column preview_manager_id uuid references bodeul.app_users(id),
    add column preview_payment_until timestamptz,
    add constraint ck_appointment_requests_payment_status
        check (payment_status_code in (
            'PENDING', 'AUTHORIZED', 'DEFERRED',
            'AWAITING_DEPOSIT', 'DEPOSIT_CONFIRMED', 'REVIEW_REQUIRED',
            'REFUND_REQUESTED', 'REFUNDED', 'CANCELED',
            'PREVIEW_MATCHING', 'PREVIEW_DEPOSIT_DUE', 'PREVIEW_CARD_SIMULATED', 'PREVIEW_DEPOSIT_SIMULATED'
        )),
    add constraint ck_appointment_requests_payment_contract
        check (
            (
                payment_method_code = 'BANK_TRANSFER'
                and payment_status_code in (
                    'AWAITING_DEPOSIT', 'DEPOSIT_CONFIRMED', 'REVIEW_REQUIRED',
                    'REFUND_REQUESTED', 'REFUNDED', 'CANCELED'
                )
            )
            or (
                payment_method_code <> 'BANK_TRANSFER'
                and payment_status_code in ('PENDING', 'AUTHORIZED', 'DEFERRED')
            )
            or (payment_method_code = 'CARD' and payment_status_code in (
                'PREVIEW_MATCHING', 'PREVIEW_CARD_SIMULATED'))
            or (payment_method_code = 'BANK_TRANSFER' and payment_status_code in (
                'PREVIEW_MATCHING', 'PREVIEW_DEPOSIT_DUE', 'PREVIEW_DEPOSIT_SIMULATED'))
        ),
    add constraint ck_appointment_preview_payment check (
        case when left(payment_status_code, 8) = 'PREVIEW_' then
            requester_role = 'PATIENT' and patient_user_id is not null and requester_user_id = patient_user_id
            and payment_approval_code = '' and payment_provider_label = '' and payment_approved_at is null
            and (payment_status_code in ('PREVIEW_CARD_SIMULATED', 'PREVIEW_DEPOSIT_SIMULATED')
                or (manager_user_id is null and status in ('REQUESTED', 'CANCELED')))
        else preview_manager_id is null and preview_payment_until is null end
    );

create index ix_appointment_preview_hold on bodeul.appointment_requests (preview_manager_id, appointment_at)
    where status = 'REQUESTED' and payment_status_code = 'PREVIEW_DEPOSIT_DUE';

drop trigger appointment_bank_transfer_payment_initialize on bodeul.appointment_requests;
drop trigger appointment_bank_transfer_cancel_transition on bodeul.appointment_requests;
create trigger appointment_bank_transfer_payment_initialize
after insert on bodeul.appointment_requests
for each row when (left(new.payment_status_code, 8) <> 'PREVIEW_')
execute function bodeul.initialize_bank_transfer_payment();
create trigger appointment_bank_transfer_cancel_transition
after update of status on bodeul.appointment_requests
for each row when (left(new.payment_status_code, 8) <> 'PREVIEW_')
execute function bodeul.transition_canceled_bank_transfer_payment();

create function bodeul.guard_preview_payment()
returns trigger language plpgsql security invoker set search_path = pg_catalog, pg_temp as $$
begin
    if tg_op = 'UPDATE' and
            (left(old.payment_status_code, 8) = 'PREVIEW_') <> (left(new.payment_status_code, 8) = 'PREVIEW_') then
        raise exception '모의 결제와 일반 결제를 전환할 수 없습니다.' using errcode = '42501';
    end if;
    if left(new.payment_status_code, 8) <> 'PREVIEW_' then return new; end if;
    if tg_op = 'INSERT' then
        if new.payment_status_code <> 'PREVIEW_MATCHING' or new.status <> 'REQUESTED'
                or new.preview_manager_id is not null or new.preview_payment_until is not null then
            raise exception '모의 결제는 매칭 대기로만 신청할 수 있습니다.' using errcode = '22023';
        end if;
        new.preview_payment_until := least(clock_timestamp() + interval '48 hours', new.appointment_at);
    elsif new.payment_method_code <> old.payment_method_code
            or (current_user <> 'bodeul_migration' and (
                new.payment_status_code <> old.payment_status_code
                or new.preview_manager_id is distinct from old.preview_manager_id
                or new.preview_payment_until is distinct from old.preview_payment_until)) then
        raise exception '모의 결제 상태는 전용 함수로만 변경할 수 있습니다.' using errcode = '42501';
    elsif new.status = 'MATCHED' and old.payment_status_code in ('PREVIEW_MATCHING', 'PREVIEW_DEPOSIT_DUE') then
        raise exception '모의 결제가 끝나기 전에는 배정할 수 없습니다.' using errcode = 'P0001';
    elsif new.status = 'CANCELED' or new.status = 'MATCHED' then
        new.preview_payment_until := null;
        new.preview_manager_id := null;
    elsif old.payment_status_code = 'PREVIEW_MATCHING' and new.payment_status_code = 'PREVIEW_MATCHING' then
        new.preview_payment_until := least(old.preview_payment_until, new.preview_payment_until, new.appointment_at);
    elsif old.payment_status_code = 'PREVIEW_DEPOSIT_DUE' and new.payment_status_code = 'PREVIEW_DEPOSIT_DUE'
            and current_user <> 'bodeul_migration' then
        raise exception '모의 입금 대기 중에는 예약을 변경할 수 없습니다.' using errcode = '42501';
    end if;
    return new;
end;
$$;
alter function bodeul.guard_preview_payment() owner to bodeul_migration;
revoke all on function bodeul.guard_preview_payment()
    from public, anon, authenticated, service_role, bodeul_admin_runtime, bodeul_retention_runtime, bodeul_core_runtime;
create trigger appointment_preview_payment_guard before insert or update on bodeul.appointment_requests
for each row execute function bodeul.guard_preview_payment();

create function bodeul.manager_match_candidates(p_manager uuid, p_include_preview boolean)
returns table (appointment_id uuid, version bigint, hospital_name text,
               appointment_at timestamptz, hospital_appointment_at timestamptz)
language sql stable security invoker set search_path = pg_catalog, pg_temp as $$
    select a.id, a.version, g.hospital_name, a.appointment_at, a.hospital_appointment_at
    from bodeul.appointment_requests a
    join bodeul.hospital_guides g
      on g.hospital_name = a.hospital_name and g.department_name = a.department_name
    where exists (select 1 from bodeul.app_users u where u.id = p_manager and u.role = 'MANAGER')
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
alter function bodeul.manager_match_candidates(uuid, boolean) owner to bodeul_migration;
revoke all on function bodeul.manager_match_candidates(uuid, boolean)
    from public, anon, authenticated, service_role, bodeul_admin_runtime, bodeul_retention_runtime;
grant execute on function bodeul.manager_match_candidates(uuid, boolean) to bodeul_core_runtime;

create or replace function bodeul.manager_match_offers(p_manager uuid)
returns table (appointment_id uuid, version bigint, hospital_name text,
               appointment_at timestamptz, hospital_appointment_at timestamptz)
language sql stable security invoker set search_path = pg_catalog, pg_temp as $$
    select * from bodeul.manager_match_candidates(p_manager, false)
$$;

-- 매니저 → 예약 순으로 잠근다. 무통장은 입금 전까지 매니저의 환자 열람권을 만들지 않는다.
create function bodeul.claim_match_with_preview(p_appointment uuid, p_manager uuid, p_version bigint)
returns uuid language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare
    booking bodeul.appointment_requests%rowtype;
begin
    perform 1 from bodeul.app_users where id = p_manager and role = 'MANAGER' for no key update;
    if not found then
        raise exception '매니저 권한이 필요합니다.' using errcode = '42501';
    end if;
    select * into booking from bodeul.appointment_requests where id = p_appointment for update;
    if not found or booking.status <> 'REQUESTED' or left(booking.payment_status_code, 8) <> 'PREVIEW_' then
        return bodeul.claim_manager_match(p_appointment, p_manager, p_version);
    end if;

    if booking.preview_payment_until is null or booking.preview_payment_until <= clock_timestamp() then
        raise exception '매칭 기한이 지났습니다.' using errcode = 'P0002';
    end if;
    if booking.payment_status_code = 'PREVIEW_DEPOSIT_DUE' then
        if booking.preview_manager_id <> p_manager then
            raise exception '다른 매니저와 매칭되었습니다.' using errcode = 'P0003';
        end if;
        if booking.version - 1 = p_version then return null; end if;
    end if;
    if booking.version is distinct from p_version then
        raise exception '예약이 변경되었습니다.' using errcode = '40001';
    end if;
    if booking.payment_status_code <> 'PREVIEW_MATCHING' or not exists (
        select 1 from bodeul.manager_match_candidates(p_manager, true) where appointment_id = p_appointment
    ) then
        raise exception '매칭 가능한 예약이 아닙니다.' using errcode = 'P0002';
    end if;
    if booking.payment_method_code = 'BANK_TRANSFER' then
        update bodeul.appointment_requests
           set payment_status_code = 'PREVIEW_DEPOSIT_DUE', preview_manager_id = p_manager,
               preview_payment_until = least(clock_timestamp() + interval '3 hours', appointment_at),
               version = version + 1, updated_at = now()
         where id = p_appointment;
        return null;
    end if;
    update bodeul.appointment_requests
       set payment_status_code = 'PREVIEW_CARD_SIMULATED', preview_manager_id = p_manager,
           preview_payment_until = null
     where id = p_appointment;
    return bodeul.claim_manager_match(p_appointment, p_manager, p_version);
end;
$$;
alter function bodeul.claim_match_with_preview(uuid, uuid, bigint) owner to bodeul_migration;
revoke all on function bodeul.claim_match_with_preview(uuid, uuid, bigint)
    from public, anon, authenticated, service_role, bodeul_admin_runtime, bodeul_retention_runtime;
grant execute on function bodeul.claim_match_with_preview(uuid, uuid, bigint) to bodeul_core_runtime;

-- 확인 화면의 금액·버전과 서버에서 다시 심사한 매니저가 모두 같을 때만 배정한다.
create function bodeul.confirm_preview_deposit(
    p_appointment uuid, p_patient uuid, p_manager uuid, p_version bigint, p_amount integer
) returns uuid language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare
    booking bodeul.appointment_requests%rowtype;
begin
    perform 1 from bodeul.app_users where id = p_manager and role = 'MANAGER' for no key update;
    if not found then
        raise exception '매니저 상태를 확인해 주세요.' using errcode = 'P0002';
    end if;
    select * into booking from bodeul.appointment_requests
     where id = p_appointment and patient_user_id = p_patient and requester_user_id = p_patient
       and requester_role = 'PATIENT' and payment_method_code = 'BANK_TRANSFER'
     for update;
    if not found or booking.payment_status_code not in ('PREVIEW_DEPOSIT_DUE', 'PREVIEW_DEPOSIT_SIMULATED') then
        raise exception '모의 입금을 확인할 수 없습니다.' using errcode = 'P0002';
    end if;
    if booking.final_price is distinct from p_amount then
        raise exception '예약 금액이 변경되었습니다.' using errcode = '40001';
    end if;
    if booking.payment_status_code = 'PREVIEW_DEPOSIT_SIMULATED' and booking.status = 'MATCHED'
            and booking.manager_user_id = p_manager and booking.version - 1 = p_version then
        return bodeul.claim_manager_match(p_appointment, p_manager, p_version);
    end if;
    if booking.status <> 'REQUESTED' or booking.preview_manager_id is distinct from p_manager
            or booking.preview_payment_until is null or booking.preview_payment_until <= clock_timestamp() then
        raise exception '모의 입금 대기 상태가 아닙니다.' using errcode = 'P0002';
    end if;
    if booking.version is distinct from p_version then
        raise exception '예약이 변경되었습니다.' using errcode = '40001';
    end if;
    update bodeul.appointment_requests
       set payment_status_code = 'PREVIEW_DEPOSIT_SIMULATED', preview_payment_until = null
     where id = p_appointment;
    return bodeul.claim_manager_match(p_appointment, p_manager, p_version);
end;
$$;
alter function bodeul.confirm_preview_deposit(uuid, uuid, uuid, bigint, integer) owner to bodeul_migration;
revoke all on function bodeul.confirm_preview_deposit(uuid, uuid, uuid, bigint, integer)
    from public, anon, authenticated, service_role, bodeul_admin_runtime, bodeul_retention_runtime;
grant execute on function bodeul.confirm_preview_deposit(uuid, uuid, uuid, bigint, integer) to bodeul_core_runtime;
