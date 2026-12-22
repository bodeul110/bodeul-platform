"use strict";

const OBSERVATION_DAYS = 7;

function summarizeVerificationSeries(timeSeries) {
  const rows = [];
  const securityTotals = {};
  const verifiedAppIds = new Set();
  let totalCount = 0;
  let verifiedCount = 0;

  for (const series of Array.isArray(timeSeries) ? timeSeries : []) {
    const count = sumSeriesPoints(series?.points);
    const security = sanitizeText(series?.metric?.labels?.security) || "UNKNOWN";
    const result = sanitizeText(series?.metric?.labels?.result) || "UNKNOWN";
    const appId = sanitizeText(series?.metric?.labels?.app_id) || "UNKNOWN";
    const service = sanitizeText(series?.resource?.labels?.service_id) || "UNKNOWN";

    rows.push({service, appId, result, security, count});
    securityTotals[security] = (securityTotals[security] || 0) + count;
    totalCount += count;

    if (result === "ALLOW" && security === "VALID" && count > 0) {
      verifiedCount += count;
      if (appId !== "UNKNOWN") {
        verifiedAppIds.add(appId);
      }
    }
  }

  rows.sort((left, right) => [left.service, left.appId, left.result, left.security]
      .join("|")
      .localeCompare([right.service, right.appId, right.result, right.security].join("|")));

  return {
    rows,
    securityTotals,
    totalCount,
    verifiedCount,
    unverifiedCount: totalCount - verifiedCount,
    verifiedAppIds: [...verifiedAppIds].sort(),
  };
}

function buildReadinessDecision({projectId, observationDays, androidApps, webApps, verification}) {
  const development = projectId === "bodeul-dev";
  const safeAndroidApps = Array.isArray(androidApps) ? androidApps : [];
  const safeWebApps = Array.isArray(webApps) ? webApps : [];
  const verifiedAppIds = new Set(verification?.verifiedAppIds || []);
  const blockers = [];

  const androidProviderReady = safeAndroidApps.length > 0 && safeAndroidApps.every((app) =>
    app.playIntegrityConfigAvailable && app.sha256Count > 0);
  const androidDebugReady = safeAndroidApps.length > 0 && safeAndroidApps.every((app) =>
    app.debugTokenCount > 0);
  const webProviderReady = safeWebApps.length > 0 && safeWebApps.every((app) =>
    app.provider === "recaptcha_enterprise");
  const webDebugReady = safeWebApps.length > 0 && safeWebApps.every((app) =>
    app.debugTokenCount > 0);
  const hasValidRequests = (apps) => apps.length > 0 && apps.every((app) =>
    app.appId && app.appId !== "UNKNOWN" && verifiedAppIds.has(app.appId));
  const androidTrafficReady = hasValidRequests(safeAndroidApps);
  const webTrafficReady = hasValidRequests(safeWebApps);
  const verifiedTrafficReady = androidTrafficReady && webTrafficReady;

  // 이 도구는 개발 Functions 시험의 선행 조건만 판단한다. 운영에서는 디버그 토큰을 요구하지 않는다.
  if (!development) {
    blockers.push("개발 프로젝트가 아닙니다. 운영 전환은 별도 인프라 감사 절차에서 확인하세요.");
  }
  if (observationDays !== OBSERVATION_DAYS) {
    blockers.push("시험 가능 여부는 최근 7일 기준으로 다시 확인하세요.");
  }
  if (!androidProviderReady) {
    blockers.push("Android Play Integrity 설정 또는 SHA-256 등록이 완료되지 않았습니다.");
  }
  if (development && !androidDebugReady) {
    blockers.push("Android debug token allowlist가 비어 있습니다.");
  }
  if (!webProviderReady) {
    blockers.push("관리자 웹의 reCAPTCHA Enterprise 등록을 확인하지 못했습니다.");
  }
  if (development && !webDebugReady) {
    blockers.push("관리자 웹 debug token allowlist가 비어 있습니다.");
  }
  if (!androidTrafficReady) {
    blockers.push("Android 앱별 ALLOW·VALID 요청을 확인하지 못했습니다.");
  }
  if (!webTrafficReady) {
    blockers.push("등록된 관리자 웹마다 ALLOW·VALID 요청을 확인하지 못했습니다.");
  }

  return {
    status: blockers.length === 0 ? "READY_FOR_CONTROLLED_FUNCTIONS_TEST" : "HOLD",
    gates: {
      androidProviderReady,
      androidDebugReady,
      webProviderReady,
      webDebugReady,
      androidTrafficReady,
      webTrafficReady,
      verifiedTrafficReady,
    },
    blockers,
    manualChecks: [
      "Android release Play Integrity 토큰과 주요 사용자 흐름을 실기기에서 확인합니다.",
      "관리자 웹 preview/live에서 App Check 토큰과 주요 운영 흐름을 확인합니다.",
      "강제 전환 직전 서비스별 App Check 메트릭을 다시 확인합니다.",
    ],
  };
}

function sumSeriesPoints(points) {
  let total = 0;
  for (const point of Array.isArray(points) ? points : []) {
    const value = Number(point?.value?.int64Value || 0);
    if (Number.isSafeInteger(value) && value > 0) {
      total += value;
    }
  }
  return total;
}

function sanitizeText(value) {
  if (value === null || value === undefined) {
    return "";
  }
  return String(value).trim();
}

module.exports = {
  OBSERVATION_DAYS,
  buildReadinessDecision,
  summarizeVerificationSeries,
};
