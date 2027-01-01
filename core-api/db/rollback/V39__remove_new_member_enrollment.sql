-- 이미 연결한 회원과 예약은 보존하고 등록 경로만 제거한다.
begin;
set local role bodeul_migration;
lock table bodeul.app_users in access exclusive mode;
drop function bodeul.enroll_new_member(text,text,text,text,text);
do $$
begin
    if not exists (select 1 from bodeul.app_users where signup_contact_phone is not null) then
        alter table bodeul.app_users drop column signup_contact_phone;
    end if;
end;
$$;
commit;
