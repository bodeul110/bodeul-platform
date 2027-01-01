-- 기존 항목이나 삭제 이력이 있으면 접근을 끊고 비공개 테이블과 감사 기록은 보존한다.
begin;
set local role bodeul_migration;
lock table bodeul.preview_qualification_reviews in access exclusive mode;
drop function bodeul.review_preview_qualification(uuid,uuid,text,bigint,text,text);
drop function bodeul.inspect_preview_qualification(uuid,uuid,text);
drop function bodeul.require_preview_qualification_reviewer(uuid,uuid);
drop function bodeul.write_preview_qualification(uuid,text,bigint,bytea);
drop function bodeul.read_preview_qualifications(uuid);
do $$
begin
    if not exists (select 1 from bodeul.preview_qualification_reviews) then
        drop table bodeul.preview_qualification_reviews;
    end if;
end;
$$;
commit;
