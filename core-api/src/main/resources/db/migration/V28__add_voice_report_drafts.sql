-- 진료 녹음으로 만든 리포트 초안과 그 분석 일감이다. 확정 리포트(session_reports)와 섞지 않는다.
-- 보호자·환자에게는 매니저가 확인해 저장한 리포트만 보인다. Data API·관리자 웹에는 공개하지 않는다.
create table bodeul.voice_report_drafts (
    id uuid primary key default gen_random_uuid(),
    companion_session_id uuid not null,
    requested_by_user_id uuid,
    client_request_id uuid not null,
    status text not null,
    audio_storage_path text,
    audio_content_type text,
    audio_size_bytes bigint,
    department text,
    speakers integer,
    consult_date date,
    attempt integer not null default 0,
    claimed_by text,
    claimed_at timestamptz,
    lease_expires_at timestamptz,
    result jsonb,
    error_code text,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    queued_at timestamptz,
    finished_at timestamptz,
    expires_at timestamptz not null,
    purged_at timestamptz,
    constraint fk_voice_report_drafts_session
        foreign key (companion_session_id) references bodeul.companion_sessions (id)
            on delete cascade,
    constraint fk_voice_report_drafts_requester
        foreign key (requested_by_user_id) references bodeul.app_users (id)
            on delete set null,
    constraint uq_voice_report_drafts_request unique (companion_session_id, client_request_id),
    constraint uq_voice_report_drafts_storage_path unique (audio_storage_path),
    constraint ck_voice_report_drafts_status check (
        status in ('UPLOADING', 'QUEUED', 'PROCESSING', 'READY', 'FAILED', 'CONFIRMED', 'DISCARDED')),
    constraint ck_voice_report_drafts_audio check (
        (audio_storage_path is null or btrim(audio_storage_path) <> '')
        and (audio_size_bytes is null or (audio_size_bytes > 0 and audio_size_bytes <= 209715200))
        and (audio_content_type is null or char_length(audio_content_type) between 1 and 100)),
    constraint ck_voice_report_drafts_params check (
        (speakers is null or speakers between 1 and 6)
        and (department is null or char_length(department) between 1 and 50)),
    constraint ck_voice_report_drafts_attempt check (attempt >= 0 and attempt <= 20),
    -- 처리 중인 일감에는 가져간 시각과 기한이 반드시 있다. 기한이 지나면 다시 내준다.
    constraint ck_voice_report_drafts_lease check (
        status <> 'PROCESSING'
        or (attempt >= 1 and claimed_at is not null and lease_expires_at is not null
            and lease_expires_at > claimed_at)),
    constraint ck_voice_report_drafts_claimed_by check (
        claimed_by is null or char_length(claimed_by) <= 128),
    -- 결과에는 대화록이 통째로 들어 있다. 초안이 준비된 동안에만 두고, 파기하면 비운다.
    constraint ck_voice_report_drafts_result check (
        result is null
        or (status in ('READY', 'CONFIRMED') and purged_at is null
            and jsonb_typeof(result) = 'object' and octet_length(result::text) <= 2097152)),
    constraint ck_voice_report_drafts_error_code check (
        error_code is null or error_code ~ '^[a-z][a-z0-9_]{0,63}$'),
    constraint ck_voice_report_drafts_expiry check (
        expires_at > created_at and expires_at <= created_at + interval '24 hours')
);

comment on table bodeul.voice_report_drafts is
    '진료 녹음 리포트 초안과 분석 일감. 최대 24시간 보관하며 확정 리포트의 원본으로 쓰지 않는다.';
comment on column bodeul.voice_report_drafts.attempt is
    '분석 작업기에 내준 횟수. 결과와 실패 알림은 지금 내준 번호와 같을 때만 받는다.';
comment on column bodeul.voice_report_drafts.result is
    '분석 결과 원문(리포트 초안, 화자, 대화록). 건강정보이므로 만료 시 NULL 로 파기한다.';
comment on column bodeul.voice_report_drafts.purged_at is
    '결과 원문 파기 시각. 파기 뒤에는 상태와 오류 코드, 시각만 남는다.';

create index ix_voice_report_drafts_queue on bodeul.voice_report_drafts (queued_at)
    where status = 'QUEUED';
create index ix_voice_report_drafts_lease on bodeul.voice_report_drafts (lease_expires_at)
    where status = 'PROCESSING';
create index ix_voice_report_drafts_session on bodeul.voice_report_drafts (companion_session_id, created_at desc);
create index ix_voice_report_drafts_expiry on bodeul.voice_report_drafts (expires_at)
    where purged_at is null;

revoke all on table bodeul.voice_report_drafts
    from public, anon, authenticated, service_role, bodeul_admin_runtime, bodeul_retention_runtime;
grant select, insert, update on table bodeul.voice_report_drafts to bodeul_core_runtime;
alter table bodeul.voice_report_drafts enable row level security;
create policy voice_report_drafts_core_select on bodeul.voice_report_drafts
    for select to bodeul_core_runtime using (true);
create policy voice_report_drafts_core_insert on bodeul.voice_report_drafts
    for insert to bodeul_core_runtime with check (true);
create policy voice_report_drafts_core_update on bodeul.voice_report_drafts
    for update to bodeul_core_runtime using (true) with check (true);
