-- 현재 단계의 담당자만 해당 단계의 기록을 저장한다. 기존 현장 메모는 추정 이관하지 않는다.
create table bodeul.companion_step_notes (
    session_id uuid not null references bodeul.companion_sessions(id) on delete cascade,
    manager_user_id uuid not null references bodeul.app_users(id),
    step_code text not null check (step_code in (
        'HOSPITAL_ROUTE', 'RECEPTION_QUEUE', 'VITALS_CHECK', 'CONSULTATION_SUPPORT',
        'CONSULTATION_SUMMARY', 'PAYMENT_EVIDENCE', 'PHARMACY_ROUTE',
        'LEGACY_CORE_CONSULTATION', 'LEGACY_CORE_PAYMENT', 'LEGACY_CORE_RECEPTION'
    )),
    body text not null check (char_length(body) <= 2000),
    completed_at timestamptz,
    expires_at timestamptz not null default (now() + interval '1 year'),
    legal_hold_until timestamptz,
    primary key (session_id, step_code)
);
revoke all on bodeul.companion_step_notes from public, anon, authenticated, service_role, bodeul_admin_runtime;
grant select, insert (session_id, manager_user_id, step_code, body), update (body)
    on bodeul.companion_step_notes to bodeul_core_runtime;
alter table bodeul.companion_step_notes enable row level security;
create policy step_notes_core on bodeul.companion_step_notes to bodeul_core_runtime
    using (true) with check (true);
create index ix_step_notes_expiry on bodeul.companion_step_notes(expires_at, session_id, step_code);

-- 체류 시간은 안내 시작 시각이 아니라 입성·수납 단계 완료 시각으로만 계산한다.
create function bodeul.mark_companion_step_completed() returns trigger
language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare
    code text := old.guide_steps_snapshot -> (old.current_step_order - 1) ->> 'code';
begin
    if new.pharmacy_completed is distinct from old.pharmacy_completed
        and new.manager_user_id is not null and new.manager_user_id = old.manager_user_id
        and old.current_step_order > 0 and code = 'MEDICATION_CONFIRMATION' then
        insert into bodeul.companion_step_notes as n (session_id, manager_user_id, step_code, body, completed_at)
            values (old.id, old.manager_user_id, 'PHARMACY_ROUTE', '',
                    case when new.pharmacy_completed then statement_timestamp() end)
        on conflict (session_id, step_code) do update set completed_at = excluded.completed_at
            where n.manager_user_id = excluded.manager_user_id
              and (n.legal_hold_until is null or n.legal_hold_until <= now());
    end if;
    if old.current_step_order > 0 and new.current_step_order = old.current_step_order + 1
        and new.manager_user_id is not null and new.manager_user_id = old.manager_user_id
        and code in ('HOSPITAL_ROUTE', 'PAYMENT_EVIDENCE') then
        insert into bodeul.companion_step_notes as n (session_id, manager_user_id, step_code, body, completed_at)
            values (old.id, old.manager_user_id, code, '', statement_timestamp())
        on conflict (session_id, step_code) do update set completed_at = excluded.completed_at
            where n.completed_at is null and n.manager_user_id = excluded.manager_user_id
              and (n.legal_hold_until is null or n.legal_hold_until <= now());
    end if;
    return new;
end $$;
alter function bodeul.mark_companion_step_completed() owner to bodeul_migration;
revoke all on function bodeul.mark_companion_step_completed() from public, anon, authenticated,
    service_role, bodeul_admin_runtime, bodeul_core_runtime;
create trigger companion_step_finished after update of current_step_order, pharmacy_completed on bodeul.companion_sessions
    for each row execute function bodeul.mark_companion_step_completed();

alter table bodeul.retention_job_runs
    add column step_note_candidates bigint,
    add column step_notes_purged bigint not null default 0;

-- 기존 실행의 확정된 시점·모드만 사용한다. 원문 조회 권한 없이 제한된 건수만 반환한다.
create function bodeul.process_expired_step_notes(p_job uuid, p_apply boolean, p_limit integer)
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
        select count(*) into n from bodeul.companion_step_notes where expires_at <= cutoff
            and (legal_hold_until is null or legal_hold_until <= cutoff);
        update bodeul.retention_job_runs set step_note_candidates = coalesce(step_note_candidates, n) where id = p_job;
    else
        if job.step_note_candidates is null then raise exception '후보 집계가 필요합니다.' using errcode = '22023'; end if;
        with batch as (
            select session_id, step_code from bodeul.companion_step_notes where expires_at <= cutoff
                and (legal_hold_until is null or legal_hold_until <= cutoff)
                order by expires_at, session_id, step_code limit p_limit for update skip locked
        ) delete from bodeul.companion_step_notes f using batch where f.session_id = batch.session_id and f.step_code = batch.step_code;
        get diagnostics n = row_count;
        update bodeul.retention_job_runs set step_notes_purged = step_notes_purged + n where id = p_job;
    end if;
    return n;
end $$;
alter function bodeul.process_expired_step_notes(uuid,boolean,integer) owner to bodeul_migration;
revoke all on function bodeul.process_expired_step_notes(uuid,boolean,integer) from public, anon, authenticated,
    service_role, bodeul_admin_runtime, bodeul_core_runtime;
grant execute on function bodeul.process_expired_step_notes(uuid,boolean,integer) to bodeul_retention_runtime;
