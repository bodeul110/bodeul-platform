-- 모의 예약이 있으면 일괄 삭제하거나 실제 결제로 변환하지 않는다.
do $$
begin
    if exists (select 1 from bodeul.appointment_requests where left(payment_status_code, 8) = 'PREVIEW_') then
        raise exception '모의 결제 예약을 먼저 점검해 주세요.';
    end if;
end;
$$;
drop function bodeul.confirm_preview_deposit(uuid, uuid, uuid, bigint, integer);
drop function bodeul.claim_match_with_preview(uuid, uuid, bigint);
create or replace function bodeul.manager_match_offers(p_manager uuid)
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
        or (a.payment_method_code = 'BANK_TRANSFER' and a.payment_status_code = 'DEPOSIT_CONFIRMED'))
      and not exists (
          select 1 from bodeul.companion_sessions s where s.appointment_request_id = a.id
      )
      and not exists (
          select 1 from bodeul.appointment_requests other
          where other.manager_user_id = p_manager and other.status in ('MATCHED', 'IN_PROGRESS')
            and other.appointment_at < greatest(a.appointment_at + interval '2 hours', a.hospital_appointment_at)
            and a.appointment_at < greatest(other.appointment_at + interval '2 hours', other.hospital_appointment_at)
      )
$$;
drop function bodeul.manager_match_candidates(uuid, boolean);
drop trigger appointment_preview_payment_guard on bodeul.appointment_requests;
drop function bodeul.guard_preview_payment();
drop trigger appointment_bank_transfer_payment_initialize on bodeul.appointment_requests;
drop trigger appointment_bank_transfer_cancel_transition on bodeul.appointment_requests;
create trigger appointment_bank_transfer_payment_initialize
after insert on bodeul.appointment_requests
for each row execute function bodeul.initialize_bank_transfer_payment();
create trigger appointment_bank_transfer_cancel_transition
after update of status on bodeul.appointment_requests
for each row execute function bodeul.transition_canceled_bank_transfer_payment();

alter table bodeul.appointment_requests
    drop constraint ck_appointment_requests_payment_status,
    drop constraint ck_appointment_requests_payment_contract,
    drop constraint ck_appointment_preview_payment,
    drop column preview_manager_id,
    drop column preview_payment_until,
    add constraint ck_appointment_requests_payment_status
        check (payment_status_code in (
            'PENDING', 'AUTHORIZED', 'DEFERRED',
            'AWAITING_DEPOSIT', 'DEPOSIT_CONFIRMED', 'REVIEW_REQUIRED',
            'REFUND_REQUESTED', 'REFUNDED', 'CANCELED'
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
        );
