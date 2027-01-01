-- 직접 신청과 별도로, 본인이 승인한 검수용 원문에만 모의 결제를 연결한다.
alter table bodeul.appointment_requests drop constraint ck_appointment_preview_payment,
    add constraint ck_appointment_preview_payment check (
        case when left(payment_status_code, 8) = 'PREVIEW_' then
            patient_user_id is not null and requester_user_id is not null and (
                (requester_role = 'PATIENT' and requester_user_id = patient_user_id)
                or (requester_role = 'GUARDIAN' and guardian_user_id is not null
                    and requester_user_id = guardian_user_id and guardian_user_id <> patient_user_id)
            )
            and payment_approval_code = '' and payment_provider_label = '' and payment_approved_at is null
            and (payment_status_code in ('PREVIEW_CARD_SIMULATED', 'PREVIEW_DEPOSIT_SIMULATED')
                or (manager_user_id is null and status in ('REQUESTED', 'CANCELED')))
        else preview_manager_id is null and preview_payment_until is null end
    );

create function bodeul.guard_approved_preview_booking()
returns trigger language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
begin
    if tg_op = 'UPDATE' then
        if (new.requester_role, new.requester_user_id, new.patient_user_id, new.guardian_user_id,
                new.client_request_id, new.create_request_fingerprint) is distinct from
            (old.requester_role, old.requester_user_id, old.patient_user_id, old.guardian_user_id,
                old.client_request_id, old.create_request_fingerprint) then
            raise exception '대리 신청 당사자를 바꿀 수 없습니다.' using errcode = '23514';
        end if;
        return new;
    end if;
    perform 1 from bodeul.guardian_booking_approvals a
        join bodeul.guardian_booking_drafts d using
            (guardian_user_id, patient_user_id, client_request_id, request_fingerprint)
        where a.guardian_user_id = new.guardian_user_id and a.patient_user_id = new.patient_user_id
          and a.client_request_id = new.client_request_id
          and a.request_fingerprint = new.create_request_fingerprint
          and a.revoked_at is null and a.expires_at > clock_timestamp()
          and d.expires_at > clock_timestamp() and d.purged_at is null
          and d.appointment_body -> 'previewPayment' = 'true'::jsonb
          and d.appointment_body #>> '{draft,paymentMethodCode}' = new.payment_method_code
        for update of a;
    if not found then
        raise exception '확인된 모의 예약 요청이 없습니다.' using errcode = '23514';
    end if;
    return new;
end;
$$;
alter function bodeul.guard_approved_preview_booking() owner to bodeul_migration;
revoke all on function bodeul.guard_approved_preview_booking() from public, anon, authenticated,
    service_role, bodeul_admin_runtime, bodeul_core_runtime, bodeul_retention_runtime;
create trigger approved_preview_insert before insert on bodeul.appointment_requests
    for each row when (new.requester_role = 'GUARDIAN' and left(new.payment_status_code, 8) = 'PREVIEW_')
    execute function bodeul.guard_approved_preview_booking();
create trigger approved_preview_identity before update on bodeul.appointment_requests
    for each row when ((old.requester_role = 'GUARDIAN' or new.requester_role = 'GUARDIAN')
        and left(old.payment_status_code, 8) = 'PREVIEW_')
    execute function bodeul.guard_approved_preview_booking();

-- 입금 확인은 대리 신청이어도 환자 본인만 가능하다.
create or replace function bodeul.confirm_preview_deposit(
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
     where id = p_appointment and patient_user_id = p_patient
       and payment_method_code = 'BANK_TRANSFER'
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

-- 신청 경로와 무관하게 환자 및 진행 중인 담당 매니저의 기존 조회 범위를 유지한다.
create or replace function bodeul.write_preview_care_details(
    p_create boolean, p_appointment uuid, p_patient uuid, p_version bigint,
    p_sex text, p_age integer, p_height integer, p_weight integer, p_questions text[], p_phone text
) returns boolean language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
begin
    if p_create is null or p_questions is null or cardinality(p_questions) > 4
       or array_ndims(p_questions) > 1 or exists (
            select 1 from unnest(p_questions) q
             where q is null or char_length(q) not between 1 and 100 or q <> btrim(q)
       ) then
        return false;
    end if;

    perform 1 from bodeul.appointment_requests a
    join bodeul.app_users u on u.id = a.patient_user_id and u.role = 'PATIENT'
    where a.id = p_appointment and a.version = p_version
      and a.patient_user_id = p_patient
      and a.status = 'REQUESTED' and a.manager_user_id is null and a.preview_manager_id is null
      and a.appointment_at > clock_timestamp() and a.preview_payment_until > clock_timestamp()
      and a.payment_status_code = 'PREVIEW_MATCHING'
    for update of a;
    if not found then return false; end if;

    if p_create then
        insert into bodeul.appointment_care_details (
            appointment_request_id, sex, age, height_cm, weight_kg, questions, emergency_phone
        ) values (p_appointment, p_sex, p_age, p_height, p_weight, p_questions, p_phone)
        on conflict do nothing;
    else
        update bodeul.appointment_care_details
           set questions = p_questions, emergency_phone = p_phone
         where appointment_request_id = p_appointment and sex = p_sex and age = p_age
           and height_cm = p_height and weight_kg = p_weight;
    end if;
    return found;
end;
$$;

-- 외부 자격 심사 확인 중 배정·종료·버전이 바뀌었을 수 있어 읽는 시점에도 대조한다.
create or replace function bodeul.read_preview_care_details(p_appointment uuid, p_user uuid, p_version bigint)
returns table (sex text, age integer, height_cm integer, weight_kg integer, questions text[], emergency_phone text)
language sql stable security definer set search_path = pg_catalog, pg_temp as $$
    select d.sex, d.age, d.height_cm, d.weight_kg, d.questions, d.emergency_phone
      from bodeul.appointment_care_details d
      join bodeul.appointment_requests a on a.id = d.appointment_request_id
      join bodeul.app_users u on u.id = p_user
     where a.id = p_appointment and a.version = p_version
       and left(a.payment_status_code, 8) = 'PREVIEW_'
       and ((u.role = 'PATIENT' and a.patient_user_id = u.id)
           or (u.role = 'MANAGER' and a.manager_user_id = u.id and a.status in ('MATCHED', 'IN_PROGRESS')
               and exists (
                   select 1 from bodeul.companion_sessions s
                    where s.appointment_request_id = a.id and s.manager_user_id = u.id
                      and s.current_status in ('READY', 'MEETING', 'WAITING', 'IN_TREATMENT', 'PAYMENT')
                      and s.care_ended_at is null and s.completed_at is null and s.canceled_at is null
               )));
$$;
