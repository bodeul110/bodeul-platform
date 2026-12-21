-- 기존 일정은 하나뿐이다. 진료 시각을 입력한 적 없는 예약은 NULL로 유지한다.
alter table bodeul.appointment_requests
    add column hospital_appointment_at timestamptz,
    add constraint ck_appointment_hospital_time check (
        hospital_appointment_at is null or (
            appointment_at is not null
            and hospital_appointment_at >= appointment_at
            and (hospital_appointment_at at time zone 'Asia/Seoul')::date
                = (appointment_at at time zone 'Asia/Seoul')::date
        )
    );
comment on column bodeul.appointment_requests.hospital_appointment_at
    is '만남과 구별해 입력한 병원 예약 시각. 미입력한 종전 예약은 NULL';
