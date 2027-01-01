-- 기존 대화와 증빙은 종전 세션에만 남긴다. 재배정 시 새 세션이 예약에 연결된다.
alter table bodeul.companion_sessions
    alter column appointment_request_id drop not null,
    add constraint ck_detached_canceled_assignment check (
        appointment_request_id is not null or (
            current_status = 'CANCELED' and canceled_at is not null
            and started_at is null and care_ended_at is null and completed_at is null
        )
    );

create table bodeul.appointment_cancellations (
    appointment_id uuid not null references bodeul.appointment_requests(id),
    prior_version bigint not null check (prior_version >= 0),
    session_id uuid unique references bodeul.companion_sessions(id),
    actor_id uuid not null references bodeul.app_users(id),
    actor_role text not null check (actor_role in ('PATIENT', 'MANAGER')),
    reason_code text not null check (reason_code in ('PERSONAL', 'HEALTH', 'TRANSPORT', 'OTHER')),
    memo text not null,
    canceled_at timestamptz not null default now(),
    primary key (appointment_id, prior_version),
    check (actor_role = 'PATIENT' or session_id is not null),
    check (case when reason_code = 'OTHER' then char_length(memo) between 1 and 100
        and memo ~ '[^[:space:]]' else memo = '' end)
);
alter table bodeul.appointment_cancellations enable row level security;
revoke all on bodeul.appointment_cancellations
    from public, anon, authenticated, service_role, bodeul_core_runtime, bodeul_admin_runtime, bodeul_retention_runtime;

-- V22의 삭제 영향 집계 형식과 실행 권한은 유지하고 분리한 세션의 누락만 막는다.
create or replace function bodeul.account_deletion_postgres_inventory(p_user_id uuid)
returns table (
    profile_count bigint,
    appointment_count bigint,
    active_appointment_count bigint,
    companion_session_count bigint,
    active_companion_session_count bigint,
    session_report_count bigint,
    appointment_follow_up_count bigint,
    assignment_audit_count bigint,
    related_chat_message_count bigint,
    sent_chat_message_count bigint,
    related_chat_attachment_count bigint,
    related_chat_read_receipt_count bigint,
    related_location_count bigint,
    active_legal_hold_count bigint,
    bank_transfer_payment_count bigint,
    payment_event_count bigint
)
language sql
stable
security definer
set search_path = bodeul, pg_temp
as $$
    with related_appointments as (
        select appointment.id, appointment.status
        from bodeul.appointment_requests appointment
        where appointment.patient_user_id = p_user_id
           or appointment.guardian_user_id = p_user_id
           or appointment.manager_user_id = p_user_id
           or appointment.requester_user_id = p_user_id
    ),
    related_sessions as (
        select session.id, session.current_status
        from bodeul.companion_sessions session
        join bodeul.appointment_requests appointment
          on appointment.id = session.appointment_request_id
        where session.manager_user_id = p_user_id
           or appointment.patient_user_id = p_user_id
           or appointment.guardian_user_id = p_user_id
           or appointment.manager_user_id = p_user_id
           or appointment.requester_user_id = p_user_id
        union all
        -- 기존 채팅과 법적 보존은 원래 참여자에게만 귀속한다. 재배정된 담당자는 제외한다.
        select session.id, session.current_status
        from bodeul.companion_sessions session
        join bodeul.appointment_cancellations cancellation
          on cancellation.session_id = session.id and cancellation.actor_role = 'MANAGER'
        join bodeul.appointment_requests appointment
          on appointment.id = cancellation.appointment_id
        where session.appointment_request_id is null
          and p_user_id in (session.manager_user_id, appointment.patient_user_id,
                            appointment.guardian_user_id, appointment.requester_user_id)
    ),
    related_messages as (
        select message.id, message.legal_hold_until
        from bodeul.companion_chat_messages message
        where message.companion_session_id in (select session.id from related_sessions session)
           or message.sender_user_id = p_user_id
    ),
    related_attachments as (
        select attachment.id, attachment.legal_hold_until
        from bodeul.companion_chat_attachments attachment
        where attachment.chat_message_id in (select message.id from related_messages message)
    ),
    related_read_receipts as (
        select receipt.companion_session_id, receipt.user_id
        from bodeul.companion_chat_read_receipts receipt
        where receipt.companion_session_id in (select session.id from related_sessions session)
           or receipt.user_id = p_user_id
           or receipt.last_read_message_id in (select message.id from related_messages message)
    ),
    related_locations as (
        select location.id, location.legal_hold_until
        from bodeul.companion_session_locations location
        where location.companion_session_id in (select session.id from related_sessions session)
           or location.manager_user_id = p_user_id
    ),
    related_follow_ups as (
        select follow_up.appointment_request_id
        from bodeul.appointment_follow_ups follow_up
        where follow_up.appointment_request_id in (
                select appointment.id from related_appointments appointment
            )
           or follow_up.review_saved_by_user_id = p_user_id
           or follow_up.settlement_follow_up_saved_by_user_id = p_user_id
           or follow_up.support_escalated_by_user_id = p_user_id
    ),
    related_bank_transfer_payments as (
        select payment.appointment_request_id
        from bodeul.appointment_bank_transfer_payments payment
        where payment.appointment_request_id in (
                select appointment.id from related_appointments appointment
            )
           or payment.confirmed_by_admin_user_id = p_user_id
    ),
    related_payment_events as (
        select event.id
        from bodeul.appointment_payment_events event
        where event.appointment_request_id in (
                select appointment.id from related_appointments appointment
            )
           or event.actor_user_id = p_user_id
    ),
    active_legal_holds as (
        select message.id
        from related_messages message
        where message.legal_hold_until > now()
        union all
        select attachment.id
        from related_attachments attachment
        where attachment.legal_hold_until > now()
        union all
        select location.id
        from related_locations location
        where location.legal_hold_until > now()
    )
    select
        (select count(*) from bodeul.app_users app_user where app_user.id = p_user_id),
        (select count(*) from related_appointments),
        (select count(*) from related_appointments appointment
            where appointment.status not in ('COMPLETED', 'CANCELED')),
        (select count(*) from related_sessions),
        (select count(*) from related_sessions session
            where session.current_status not in ('COMPLETED', 'CANCELED')),
        (select count(*) from bodeul.session_reports report
            where report.companion_session_id in (select session.id from related_sessions session)),
        (select count(*) from related_follow_ups),
        (select count(*) from bodeul.companion_session_assignment_audits audit
            where audit.appointment_request_id in (
                    select appointment.id from related_appointments appointment
                )
               or audit.companion_session_id in (select session.id from related_sessions session)
               or audit.previous_manager_user_id = p_user_id
               or audit.assigned_manager_user_id = p_user_id
               or audit.actor_admin_user_id = p_user_id),
        (select count(*) from related_messages),
        (select count(*) from bodeul.companion_chat_messages message
            where message.sender_user_id = p_user_id),
        (select count(*) from related_attachments),
        (select count(*) from related_read_receipts),
        (select count(*) from related_locations),
        (select count(*) from active_legal_holds),
        (select count(*) from related_bank_transfer_payments),
        (select count(*) from related_payment_events);
$$;

-- 예약 취소 트랜잭션에서 결제·동의 갱신과 함께 기록한다. 이전 앱의 취소 이력은 추정하지 않는다.
create function bodeul.record_patient_cancellation(
    p_appointment uuid, p_patient uuid, p_version bigint, p_reason text, p_memo text
) returns void language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
begin
    insert into bodeul.appointment_cancellations
        (appointment_id, prior_version, session_id, actor_id, actor_role, reason_code, memo)
    select a.id, p_version, s.id, p_patient, 'PATIENT', p_reason, p_memo
      from bodeul.appointment_requests a
      left join bodeul.companion_sessions s on s.appointment_request_id = a.id
     where a.id = p_appointment and a.patient_user_id = p_patient
       and a.status = 'CANCELED' and a.version - 1 = p_version
       and (s.id is null or s.current_status = 'CANCELED');
    if not found then
        raise exception '취소 상태를 다시 확인해 주세요.' using errcode = 'P0002';
    end if;
end;
$$;

-- 매니저 본인의 취소는 환자의 예약 취소나 결제 환불이 아니다.
create function bodeul.release_manager_match(
    p_appointment uuid, p_manager uuid, p_version bigint, p_reason text, p_memo text
) returns void language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare
    booking bodeul.appointment_requests%rowtype;
    released uuid;
begin
    perform 1 from bodeul.app_users where id = p_manager and role = 'MANAGER' for no key update;
    if not found then
        raise exception '매니저 권한이 필요합니다.' using errcode = '42501';
    end if;
    select * into booking from bodeul.appointment_requests
     where id = p_appointment and manager_user_id = p_manager and status = 'MATCHED' for update;
    if not found or booking.appointment_at <= clock_timestamp() then
        raise exception '동행 시작 전 담당자만 취소할 수 있습니다.' using errcode = 'P0002';
    end if;
    if booking.version is distinct from p_version then
        raise exception '예약이 변경되었습니다.' using errcode = '40001';
    end if;

    -- 취소와 연결 해제는 한 번에 처리해야 예약의 보호자 동의 만료 시점이 설정되지 않는다.
    update bodeul.companion_sessions
       set appointment_request_id = null, current_status = 'CANCELED', canceled_at = now(),
           version = version + 1, updated_at = now()
     where appointment_request_id = p_appointment and manager_user_id = p_manager
       and current_status = 'READY' and started_at is null and canceled_at is null
       and care_ended_at is null and completed_at is null
    returning id into released;
    if not found or booking.appointment_at <= clock_timestamp() then
        raise exception '동행을 취소할 수 없습니다.' using errcode = 'P0002';
    end if;
    insert into bodeul.appointment_cancellations
        (appointment_id, prior_version, session_id, actor_id, actor_role, reason_code, memo)
    values (p_appointment, p_version, released, p_manager, 'MANAGER', p_reason, p_memo);
    update bodeul.appointment_requests
       set manager_user_id = null, status = 'REQUESTED', version = version + 1, updated_at = now()
     where id = p_appointment;
end;
$$;

-- 재배정된 담당자와 보호자에게는 이전 취소 이력을 노출하지 않는다.
create function bodeul.read_appointment_cancellation(p_appointment uuid, p_reader uuid)
returns table (actor_role text, reason_code text, memo text, canceled_at timestamptz)
language sql stable security definer set search_path = pg_catalog, pg_temp as $$
    select c.actor_role, c.reason_code, case when c.actor_id = p_reader then c.memo end, c.canceled_at
      from bodeul.appointment_requests a
      join bodeul.appointment_cancellations c on c.appointment_id = a.id
     where a.id = p_appointment
       and ((a.status = 'REQUESTED' and c.actor_role = 'MANAGER' and a.patient_user_id = p_reader)
         or (a.status = 'CANCELED' and c.actor_role = 'PATIENT'
             and p_reader in (a.patient_user_id, a.manager_user_id)))
     order by c.prior_version desc limit 1
$$;

revoke all on function bodeul.record_patient_cancellation(uuid, uuid, bigint, text, text),
    bodeul.release_manager_match(uuid, uuid, bigint, text, text),
    bodeul.read_appointment_cancellation(uuid, uuid)
    from public, anon, authenticated, service_role, bodeul_admin_runtime, bodeul_retention_runtime;
grant execute on function bodeul.record_patient_cancellation(uuid, uuid, bigint, text, text),
    bodeul.release_manager_match(uuid, uuid, bigint, text, text),
    bodeul.read_appointment_cancellation(uuid, uuid)
    to bodeul_core_runtime;

-- 수동 배정도 직전에 취소한 담당자에게 과거 환자 정보를 다시 열어 주지 않는다.
create function bodeul.guard_released_assignment()
returns trigger language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
begin
    if exists (select 1 from bodeul.appointment_cancellations c
                where c.appointment_id = new.appointment_request_id
                  and c.actor_role = 'MANAGER' and c.actor_id = new.manager_user_id) then
        raise exception '해당 동행을 취소한 매니저는 다시 배정할 수 없습니다.' using errcode = 'P0002';
    end if;
    return new;
end;
$$;
revoke all on function bodeul.guard_released_assignment()
    from public, anon, authenticated, service_role, bodeul_core_runtime, bodeul_admin_runtime, bodeul_retention_runtime;
create trigger guard_released_assignment_before_insert
before insert on bodeul.companion_sessions for each row execute function bodeul.guard_released_assignment();

-- V33의 일정·결제·자격 조건에 반납자 제외와 모의 결제 완료 건의 재배정만 추가한다.
create or replace function bodeul.manager_match_candidates(p_manager uuid, p_include_preview boolean)
returns table (appointment_id uuid, version bigint, hospital_name text,
               appointment_at timestamptz, hospital_appointment_at timestamptz)
language sql stable security definer set search_path = pg_catalog, pg_temp as $$
    select a.id, a.version, g.hospital_name, a.appointment_at, a.hospital_appointment_at
    from bodeul.appointment_requests a
    join bodeul.hospital_guides g
      on g.hospital_name = a.hospital_name and g.department_name = a.department_name
    where exists (select 1 from bodeul.app_users u where u.id = p_manager and u.role = 'MANAGER')
      and not exists (
          select 1 from bodeul.appointment_cancellations c
           where c.appointment_id = a.id and c.actor_role = 'MANAGER' and c.actor_id = p_manager
      )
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
        or (p_include_preview and a.preview_manager_id is null
            and a.payment_status_code in ('PREVIEW_CARD_SIMULATED', 'PREVIEW_DEPOSIT_SIMULATED')
            and exists (select 1 from bodeul.appointment_cancellations c
                         where c.appointment_id = a.id and c.actor_role = 'MANAGER'))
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

create or replace function bodeul.claim_match_with_preview(p_appointment uuid, p_manager uuid, p_version bigint)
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

    if booking.payment_status_code in ('PREVIEW_CARD_SIMULATED', 'PREVIEW_DEPOSIT_SIMULATED') then
        -- 이미 결제한 예약은 입금 재요청 없이 V32의 배정·감사 경로로 보낸다.
        if not exists (select 1 from bodeul.manager_match_candidates(p_manager, true)
                        where appointment_id = p_appointment) then
            raise exception '다시 매칭할 수 없는 예약입니다.' using errcode = 'P0002';
        end if;
        update bodeul.appointment_requests set preview_manager_id = p_manager where id = p_appointment;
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
