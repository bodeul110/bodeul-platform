-- 개발 옵션을 끈 뒤 확인한다. 접수 정보가 남아 있으면 자동 삭제하지 않는다.
begin;
set local role bodeul_migration;
lock table bodeul.appointment_care_details in access exclusive mode;
do $$
begin
    if exists (select 1 from bodeul.appointment_care_details) then
        raise exception '예약 부가 정보가 남아 있어 롤백하지 않습니다.';
    end if;
end;
$$;
drop function bodeul.read_preview_care_details(uuid,uuid,bigint);
drop function bodeul.write_preview_care_details(boolean,uuid,uuid,bigint,text,integer,integer,integer,text[],text);
drop table bodeul.appointment_care_details;
commit;
