-- 검수 사진이 있으면 테이블을 잠근 채 보존하고 접근 경로만 제거한다.
begin;
set local role bodeul_migration;
lock table bodeul.preview_manager_portraits in access exclusive mode;
drop function bodeul.read_preview_manager_portrait(uuid,uuid,uuid,boolean);
drop function bodeul.write_preview_manager_portrait(uuid,bigint,text,bytea);
do $$
begin
    if not exists (select 1 from bodeul.preview_manager_portraits) then
        drop table bodeul.preview_manager_portraits;
    end if;
end;
$$;
commit;
