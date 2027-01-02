-- 실제 기록이 남아 있으면 원본을 보존한 뒤 별도 검토한다.
begin;
-- 보관 작업·단계 완료도 기록 테이블보다 먼저 잠근다. 작업 중이면 기다리지 않고 중단한다.
lock table bodeul.retention_job_runs, bodeul.companion_sessions, bodeul.companion_step_notes
    in access exclusive mode nowait;
do $$ begin
    if exists (select from bodeul.companion_step_notes) then
        raise exception '단계별 동행 기록이 남아 있어 롤백할 수 없습니다.';
    end if;
    if exists (select from bodeul.retention_job_runs
            where step_note_candidates is not null or step_notes_purged <> 0) then
        raise exception '단계별 동행 기록의 보관 집계 이력이 남아 있어 롤백할 수 없습니다.';
    end if;
end $$;
drop trigger companion_step_finished on bodeul.companion_sessions;
drop function bodeul.mark_companion_step_completed();
drop function bodeul.process_expired_step_notes(uuid,boolean,integer);
alter table bodeul.retention_job_runs drop column step_note_candidates, drop column step_notes_purged;
drop table bodeul.companion_step_notes;
commit;
