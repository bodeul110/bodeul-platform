const assert = require("node:assert/strict");
const {randomUUID} = require("node:crypto");
const test = require("node:test");
const {PostgresRetentionRepository, runRetentionJob} = require("../src/retention");

async function seed(tx) {
  const patient = randomUUID();
  const manager = randomUUID();
  const guide = randomUUID();
  const appointment = randomUUID();
  const session = randomUUID();
  await tx`
    insert into bodeul.app_users(id, firebase_uid, role)
    values (${patient}, ${patient}, 'PATIENT'), (${manager}, ${manager}, 'MANAGER')
  `;
  await tx`
    insert into bodeul.appointment_requests(id, patient_user_id, manager_user_id, requester_user_id,
      requester_role, patient_name, hospital_name, department_name, appointment_at,
      appointment_at_epoch_millis, appointment_date_key, mobility_support_code, trip_type_code,
      manager_gender_preference_code, status, payment_method_code, coupon_code, payment_status_code, created_at)
    values (${appointment}, ${patient}, ${manager}, ${patient}, 'PATIENT', '합성 환자', '합성 병원', '검증과',
      now(), 1800000000000, '2027-01-15', 'INDEPENDENT', 'ONE_WAY', 'ANY', 'MATCHED', 'CARD', 'NONE', 'PENDING', now())
  `;
  await tx`
    insert into bodeul.hospital_guides(id, hospital_name, department_name, step_contract_version, steps)
    select ${guide}, '합성 병원', '검증과', 1, jsonb_agg(jsonb_build_object('order', i, 'code',
      case i when 12 then 'CARE_COMPLETION' when 13 then 'MANAGER_JOURNAL' else 'STEP_' || i end,
      'title','합성 단계','description','') order by i) from generate_series(1,13) i
  `;
  await tx`
    insert into bodeul.companion_sessions(id, appointment_request_id, manager_user_id, current_step_order,
      current_status, guide_id, guide_revision, guide_step_contract_version, guide_steps_snapshot, guide_snapshot_source)
    select ${session}, ${appointment}, ${manager}, 12, 'IN_TREATMENT', id, revision, 1, steps, 'HOSPITAL_GUIDE_STEP_CODE_V1'
    from bodeul.hospital_guides where id = ${guide}
  `;
  await tx`
    insert into bodeul.companion_final_checks(session_id, manager_user_id, revision, condition_code,
      belongings_checked, notify_guardian, guardian_note, submitted, expires_at, legal_hold_until)
    values (${session}, ${manager}, 1, 'GOOD', true, false, '합성 메모', true,
      now() - interval '1 hour', now() + interval '1 day')
  `;
  return session;
}

async function audit(tx, enabled, expectedCount) {
  await tx`set local role bodeul_retention_runtime`;
  const [access] = await tx`select current_user as name,
    has_table_privilege(current_user, 'bodeul.companion_final_checks', 'select') as can_read`;
  assert.equal(access.name, "bodeul_retention_runtime");
  assert.equal(access.can_read, false);
  const database = new PostgresRetentionRepository(tx, true);
  let job;
  const begin = database.beginJob.bind(database);
  database.beginJob = async (...args) => {
    job = await begin(...args);
    return job;
  };
  const summary = await runRetentionJob({
    database,
    apply: false,
    finalCheckEnabled: enabled,
    guardianBookingEnabled: true,
    // Firebase에는 접근하지 않는다. PostgreSQL 집계와 완료 기록은 실제 함수를 사용한다.
    legacyStore: {preview: async () => ({sessions: [], messageCandidates: 0, attachmentCandidates: 0,
      locationCandidates: 0, legalHoldSkips: 0})},
    managerStore: {preview: async () => ({candidates: [], legalHoldSkips: 0})},
    storage: {},
  });
  assert.equal(summary.finalCheckCandidates, expectedCount ?? undefined);
  assert.equal(summary.finalChecksPurged, enabled ? 0 : undefined);
  await tx`reset role`;
  const [run] = await tx`select mode, status, guardian_draft_checked,
      final_check_candidates::integer as candidates, final_checks_purged::integer as purged
    from bodeul.retention_job_runs where id = ${job}`;
  assert.equal(run.mode, "DRY_RUN");
  assert.equal(run.status, "COMPLETED");
  assert.equal(run.guardian_draft_checked, true);
  assert.equal(run.candidates, expectedCount);
  assert.equal(run.purged, 0);
}

test("V29 최종 확인과 보호자 예약 동시 집계에서 미집계·보존 예외·만료를 구분한다", async () => {
  const {default: postgres} = await import("postgres");
  assert.equal(process.env.PGHOST, "127.0.0.1", "로컬 전용 테스트 DB만 사용합니다.");
  const db = postgres({
    host: "127.0.0.1",
    port: Number(process.env.PGPORT),
    database: "bodeul_finalcheck_test",
    username: process.env.PGUSER,
    password: process.env.PGPASSWORD,
    max: 1, prepare: false, ssl: false, connect_timeout: 5,
    connection: {statement_timeout: 15000},
  });
  const rollback = new Error("검증 완료 후 합성 자료와 실행 이력을 함께 되돌립니다.");
  try {
    await assert.rejects(db.begin(async (tx) => {
      const [target] = await tx`select current_database() as name, not exists (
        select from bodeul.companion_final_checks) as empty`;
      assert.equal(target.name, "bodeul_finalcheck_test");
      assert.equal(target.empty, true, "기존 최종 확인 자료가 있으면 중단합니다.");
      const session = await seed(tx);
      await audit(tx, false, null);
      await audit(tx, true, 0);
      await tx`update bodeul.companion_final_checks set legal_hold_until=null where session_id=${session}`;
      await audit(tx, true, 1);
      const [row] = await tx`select guardian_note from bodeul.companion_final_checks where session_id=${session}`;
      assert.equal(row.guardian_note, "합성 메모");
      throw rollback;
    }), (error) => error === rollback);
    const [after] = await db`select count(*)::int as n from bodeul.companion_final_checks`;
    assert.equal(after.n, 0);
  } finally {
    await db.end({timeout: 5});
  }
});
