-- 격리 복구 리허설 전용. 기존 접수, 원문, 승인과 Flyway 이력은 지우지 않는다.
begin;
lock table bodeul.appointment_requests in access exclusive mode;
do $$
begin
    if exists (select 1 from bodeul.appointment_requests
        where requester_role = 'GUARDIAN' and left(payment_status_code, 8) = 'PREVIEW_') then
        raise exception '대리 검수 예약이 있어 이전 제약으로 되돌릴 수 없습니다.';
    end if;
end;
$$;
drop trigger approved_preview_identity on bodeul.appointment_requests;
drop trigger approved_preview_insert on bodeul.appointment_requests;
drop function bodeul.guard_approved_preview_booking();
alter table bodeul.appointment_requests drop constraint ck_appointment_preview_payment,
    add constraint ck_appointment_preview_payment check (
        case when left(payment_status_code, 8) = 'PREVIEW_' then
            requester_role = 'PATIENT' and patient_user_id is not null and requester_user_id = patient_user_id
            and payment_approval_code = '' and payment_provider_label = '' and payment_approved_at is null
            and (payment_status_code in ('PREVIEW_CARD_SIMULATED', 'PREVIEW_DEPOSIT_SIMULATED')
                or (manager_user_id is null and status in ('REQUESTED', 'CANCELED')))
        else preview_manager_id is null and preview_payment_until is null end
    );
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
      and a.patient_user_id = p_patient and a.requester_user_id = p_patient and a.requester_role = 'PATIENT'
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
       and a.requester_role = 'PATIENT' and a.requester_user_id = a.patient_user_id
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
commit;
