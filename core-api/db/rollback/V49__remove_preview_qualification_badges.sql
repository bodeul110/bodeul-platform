-- API를 이전 버전으로 되돌린 후에만 실행한다. 검수 원본·이력은 그대로 두고 공개 선택만 해제한다.
begin;
drop function bodeul.read_preview_badged_profile(uuid,uuid,uuid);
drop function bodeul.submit_preview_badge(uuid,text,bigint,bytea);
alter table bodeul.preview_qualification_reviews drop column badge_submission_version;
commit;
