-- 세션 단위 최종 확인. 민감한 초안·전달사항을 관리자/클라이언트에 직접 공개하지 않는다.
create table bodeul.companion_final_checks (
    session_id uuid primary key references bodeul.companion_sessions(id) on delete cascade,
    manager_user_id uuid not null references bodeul.app_users(id),
    revision bigint not null check (revision > 0),
    condition_code text not null check (condition_code in ('', 'GOOD', 'NORMAL', 'TIRED')),
    belongings_checked boolean not null,
    notify_guardian boolean not null,
    guardian_note text not null check (char_length(guardian_note) <= 500),
    submitted boolean not null,
    expires_at timestamptz not null,
    legal_hold_until timestamptz,
    check (not submitted or (condition_code <> '' and belongings_checked))
);
revoke all on bodeul.companion_final_checks from public, anon, authenticated, service_role, bodeul_admin_runtime;
grant select, insert (session_id, manager_user_id, revision, condition_code, belongings_checked,
    notify_guardian, guardian_note, submitted, expires_at), update (manager_user_id, revision, condition_code,
    belongings_checked, notify_guardian, guardian_note, submitted, expires_at)
    on bodeul.companion_final_checks to bodeul_core_runtime;
alter table bodeul.companion_final_checks enable row level security;
create policy final_checks_core on bodeul.companion_final_checks to bodeul_core_runtime
    using (true) with check (true);
create index ix_final_checks_expiry on bodeul.companion_final_checks(expires_at, session_id);

alter table bodeul.retention_job_runs
    add column final_check_candidates bigint,
    add column final_checks_purged bigint not null default 0;

-- 기존 실행의 확정된 시점·모드만 사용한다. 원문 조회 권한 없이 제한된 건수만 반환한다.
create function bodeul.process_expired_final_checks(p_job uuid, p_apply boolean, p_limit integer)
returns bigint language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare
    job bodeul.retention_job_runs%rowtype;
    cutoff timestamptz;
    n bigint;
begin
    select * into job from bodeul.retention_job_runs where id = p_job for update;
    if not found or job.status <> 'RUNNING' or p_apply is null or (p_apply and job.mode <> 'APPLY')
            or p_limit is null or p_limit not between 1 and 500 then
        raise exception '진행 중인 파기 실행과 배치 크기를 확인해 주세요.' using errcode = '22023';
    end if;
    cutoff := least(job.as_of, now());
    if not p_apply then
        select count(*) into n from bodeul.companion_final_checks where expires_at <= cutoff
            and (legal_hold_until is null or legal_hold_until <= cutoff);
        update bodeul.retention_job_runs set final_check_candidates = coalesce(final_check_candidates, n) where id = p_job;
    else
        if job.final_check_candidates is null then raise exception '후보 집계가 필요합니다.' using errcode = '22023'; end if;
        with batch as (
            select session_id from bodeul.companion_final_checks where expires_at <= cutoff
                and (legal_hold_until is null or legal_hold_until <= cutoff)
                order by expires_at, session_id limit p_limit for update skip locked
        ) delete from bodeul.companion_final_checks f using batch where f.session_id = batch.session_id;
        get diagnostics n = row_count;
        update bodeul.retention_job_runs set final_checks_purged = final_checks_purged + n where id = p_job;
    end if;
    return n;
end $$;
alter function bodeul.process_expired_final_checks(uuid,boolean,integer) owner to bodeul_migration;
revoke all on function bodeul.process_expired_final_checks(uuid,boolean,integer) from public, anon, authenticated,
    service_role, bodeul_admin_runtime, bodeul_core_runtime;
grant execute on function bodeul.process_expired_final_checks(uuid,boolean,integer) to bodeul_retention_runtime;
