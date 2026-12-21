begin;
lock table bodeul.voice_report_drafts in access exclusive mode;
do $$
begin
    if exists (select 1 from bodeul.voice_report_drafts where purged_at is null) then
        raise exception '파기되지 않은 음성 리포트 초안이 남아 있어 롤백하지 않습니다. 녹음과 결과 원문을 먼저 파기해 주세요.';
    end if;
end;
$$;
drop table bodeul.voice_report_drafts;
commit;
