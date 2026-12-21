begin;
lock table bodeul.appointment_requests in access exclusive mode;
do $$
begin
    if exists (select from bodeul.appointment_requests where hospital_appointment_at is not null) then
        raise exception '병원 예약 시각이 저장된 예약이 있어 롤백하지 않습니다.';
    end if;
end $$;
alter table bodeul.appointment_requests drop column hospital_appointment_at;
commit;
