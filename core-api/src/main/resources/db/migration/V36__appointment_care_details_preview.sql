-- 기존 목록·보호자 동의·관리자 조회에 포함되지 않는 환자 본인 접수 부가 정보.
create table bodeul.appointment_care_details (
    appointment_request_id uuid primary key references bodeul.appointment_requests(id),
    sex text not null check (sex in ('MALE', 'FEMALE')),
    age integer not null check (age between 1 and 120),
    height_cm integer not null check (height_cm between 30 and 250),
    weight_kg integer not null check (weight_kg between 1 and 350),
    questions text[] not null check (cardinality(questions) <= 4),
    emergency_phone text not null check (emergency_phone ~ '^0[0-9]{8,10}$')
);
alter table bodeul.appointment_care_details enable row level security;
revoke all on bodeul.appointment_care_details
    from public, anon, authenticated, service_role, bodeul_admin_runtime, bodeul_core_runtime;

-- 원본 예약의 생성 또는 버전 갱신과 같은 트랜잭션에서만 호출한다.
create function bodeul.write_preview_care_details(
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
create function bodeul.read_preview_care_details(p_appointment uuid, p_user uuid, p_version bigint)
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
revoke all on function bodeul.write_preview_care_details(boolean,uuid,uuid,bigint,text,integer,integer,integer,text[],text),
    bodeul.read_preview_care_details(uuid,uuid,bigint)
    from public, anon, authenticated, service_role, bodeul_admin_runtime;
grant execute on function bodeul.write_preview_care_details(boolean,uuid,uuid,bigint,text,integer,integer,integer,text[],text),
    bodeul.read_preview_care_details(uuid,uuid,bigint)
    to bodeul_core_runtime;
