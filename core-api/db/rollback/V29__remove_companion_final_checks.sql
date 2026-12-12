-- 보존할 확인·초안이 있는 환경에서는 자료를 잃지 않도록 자동 롤백을 중단한다.
begin;
lock table bodeul.companion_final_checks, bodeul.retention_job_runs in access exclusive mode;
do $$
begin
    if exists (select 1 from bodeul.companion_final_checks) or exists (
        select 1 from bodeul.retention_job_runs where status = 'RUNNING' or final_check_candidates is not null
            or final_checks_purged <> 0) then
        raise exception '최종 확인 데이터가 있어 롤백하지 않습니다.';
    end if;
end $$;
drop function bodeul.process_expired_final_checks(uuid,boolean,integer);
alter table bodeul.retention_job_runs drop column final_checks_purged, drop column final_check_candidates;
drop table bodeul.companion_final_checks;
commit;
