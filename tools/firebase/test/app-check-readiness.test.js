const assert = require("node:assert/strict");
const test = require("node:test");

const {
  buildReadinessDecision,
  summarizeVerificationSeries,
} = require("../lib/app-check-readiness");

test("App Check 검증 메트릭을 서비스와 보안 상태별로 집계한다", () => {
  const summary = summarizeVerificationSeries([
    buildSeries("firestore.googleapis.com", "android-app", "ALLOW", "VALID", [8, 2]),
    buildSeries("firestore.googleapis.com", "UNKNOWN", "ALLOW", "INVALID", [3]),
    buildSeries("firebasestorage.googleapis.com", "web-app", "ALLOW", "VALID", [4]),
  ]);

  assert.equal(summary.totalCount, 17);
  assert.equal(summary.verifiedCount, 14);
  assert.equal(summary.unverifiedCount, 3);
  assert.deepEqual(summary.verifiedAppIds, ["android-app", "web-app"]);
  assert.deepEqual(summary.securityTotals, {VALID: 14, INVALID: 3});
});

test("provider와 valid 요청이 없으면 enforcement 보류로 판단한다", () => {
  const decision = buildReadinessDecision({
    projectId: "bodeul-dev",
    observationDays: 7,
    androidApps: [{
      appId: "android-app",
      playIntegrityConfigAvailable: true,
      sha256Count: 1,
      debugTokenCount: 0,
    }],
    webApps: [{appId: "web-app", provider: "none", debugTokenCount: 0}],
    verification: {verifiedAppIds: []},
  });

  assert.equal(decision.status, "HOLD");
  assert.equal(decision.gates.androidProviderReady, true);
  assert.equal(decision.gates.androidDebugReady, false);
  assert.equal(decision.gates.webProviderReady, false);
  assert.equal(decision.gates.verifiedTrafficReady, false);
});

test("각 앱의 provider, debug token, valid 요청이 있으면 Functions 시험 단계로 넘어간다", () => {
  const decision = observed();
  assert.equal(decision.status, "READY_FOR_CONTROLLED_FUNCTIONS_TEST");
  assert.deepEqual(decision.blockers, []);
});

function observed(overrides = {}) {
  return buildReadinessDecision({
    projectId: "bodeul-dev",
    observationDays: 7,
    androidApps: [{
      appId: "android-app",
      playIntegrityConfigAvailable: true,
      sha256Count: 1,
      debugTokenCount: 1,
    }],
    webApps: [{appId: "web-app", provider: "recaptcha_enterprise", debugTokenCount: 1}],
    verification: {verifiedAppIds: ["android-app", "web-app"]},
    ...overrides,
  });
}

test("ALLOW와 VALID가 동시에 성립하는 양수 요청만 등록 앱의 증거가 된다", () => {
  const row = (id, result, security, values) => buildSeries("firestore.googleapis.com",
      id, result, security, values);
  const summary = summarizeVerificationSeries([
    row("android-app", "ALLOW", "VALID", [2]),
    row("web-app", "ALLOW", "CONSUMED", [3]),
    row("web-app", "ALLOW", "VALID", [0]),
    row("web-app", "ALLOW", "VALID", []),
    row("web-app", "DENY", "VALID", [2]),
    row("UNKNOWN", "ALLOW", "VALID", [4]),
    row("other", "ALLOW", "VALID", [1]),
  ]);
  assert.equal(summary.totalCount, 12);
  assert.equal(summary.verifiedCount, 7);
  assert.equal(summary.unverifiedCount, 5);
  assert.deepEqual(summary.verifiedAppIds, ["android-app", "other"]);
  const decision = observed({verification: summary});
  assert.equal(decision.status, "HOLD");
  assert.equal(decision.gates.androidTrafficReady, true);
  assert.equal(decision.gates.webTrafficReady, false);
  assert.equal(decision.gates.verifiedTrafficReady, false);
  assert.match(decision.blockers.join(" "), /관리자 웹.*VALID/);
});

test("기존 v3, 미지정 또는 일부 앱의 Enterprise 설정만으로 통과시키지 않는다", () => {
  for (const provider of ["recaptcha_v3", "none", undefined]) {
    const decision = observed({webApps: [
      {appId: "web-app", provider: "recaptcha_enterprise", debugTokenCount: 1},
      {appId: "second", provider, debugTokenCount: 1},
    ], verification: {verifiedAppIds: ["android-app", "web-app", "second"]}});
    assert.equal(decision.status, "HOLD");
    assert.equal(decision.gates.webProviderReady, false);
    assert.equal(decision.gates.verifiedTrafficReady, true);
  }
});

test("등록 앱이 누락되거나 여러 앱 중 하나만 VALID이면 시험을 보류한다", () => {
  assert.equal(observed({androidApps: []}).gates.verifiedTrafficReady, false);
  assert.equal(observed({webApps: []}).gates.verifiedTrafficReady, false);
  const partial = observed({webApps: ["web-app", "another"].map((appId) =>
    ({appId, provider: "recaptcha_enterprise", debugTokenCount: 1}))});
  assert.equal(partial.gates.webTrafficReady, false);
  assert.equal(partial.status, "HOLD");
});

test("운영과 미확인 프로젝트에서는 디버그 등록을 요구하거나 시험 전환을 권하지 않는다", () => {
  for (const projectId of ["bodeul-prod-110", "other-project", undefined]) {
    assert.equal(observed({projectId}).status, "HOLD");
    const result = observed({projectId,
      androidApps: [{appId: "android-app", playIntegrityConfigAvailable: true,
        sha256Count: 1, debugTokenCount: 0}],
      webApps: [{appId: "web-app", provider: "recaptcha_enterprise", debugTokenCount: 0}],
    });
    assert.equal(result.status, "HOLD");
    assert.doesNotMatch(result.blockers.join(" "), /allowlist|비어/);
  }
});

test("최근 7일 이외의 기간은 조회하되 전환 증거로 쓰지 않는다", () => {
  for (const observationDays of [undefined, 1, 30, 90]) {
    assert.equal(observed({observationDays}).status, "HOLD");
  }
});

function buildSeries(service, appId, result, security, values) {
  return {
    resource: {labels: {service_id: service}},
    metric: {labels: {app_id: appId, result, security}},
    points: values.map((value) => ({value: {int64Value: String(value)}})),
  };
}
