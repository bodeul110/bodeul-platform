begin;
set local role bodeul_migration;
lock table bodeul.preview_manager_introductions in access exclusive mode;
do $$
begin
    if exists (select 1 from bodeul.preview_manager_introductions) then
        raise exception '매니저 소개가 남아 있어 롤백할 수 없습니다.';
    end if;
end;
$$;
drop function bodeul.filtered_preview_matches(uuid,text,integer,integer);
drop function bodeul.read_preview_manager_profile(uuid,uuid,uuid);
drop function bodeul.write_preview_manager_intro(uuid,bigint,text);
drop table bodeul.preview_manager_introductions;
commit;
