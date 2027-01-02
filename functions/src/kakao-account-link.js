const {HttpsError} = require("firebase-functions/v2/https");

const PROVIDER = "oidc.kakao";
const MEMBER = new Set(["PATIENT", "GUARDIAN", "MANAGER"]);
const unavailable = () => new HttpsError("failed-precondition", "현재 계정에는 이 카카오 계정을 연동할 수 없습니다.");

function enabled(env) {
  return env.GCLOUD_PROJECT === "bodeul-dev" && env.BODEUL_KAKAO_OIDC_LINKS === "true";
}

async function lookup(read) {
  try {
    return await read();
  } catch (error) {
    if (error?.code === "auth/user-not-found") return null;
    throw new HttpsError("unavailable", "연동 상태를 확인하지 못했습니다.");
  }
}

// 커스텀 토큰을 이메일 회원 UID로 재발급하지 않는다. 연결 계정은 Firebase가 직접 ID 토큰을 검증한다.
async function kakaoLoginRoute(context, id) {
  const linked = await lookup(() => context.auth.getUserByProviderUid(PROVIDER, id));
  if (!linked) return null;
  if (!context.app || linked.disabled || linked.uid.startsWith("kakao_") || linked.uid.startsWith("naver_")
      || !linked.providerData.some(item => item.providerId === PROVIDER && item.uid === id)
      || !linked.providerData.some(item => item.providerId === "password") || !linked.emailVerified
      || !MEMBER.has(context.role) || await context.roleOf(linked.uid) !== context.role
      || await lookup(() => context.auth.getUser("kakao_" + id))
      || await context.roleOf("kakao_" + id) !== null) throw unavailable();
  return {linkedProvider: PROVIDER, subject: id};
}

// 접근 토큰은 본인·중복 여부 확인에만 사용하고, 실제 계정 연결은 Firebase linkWithCredential에서 처리한다.
async function checkKakaoLink(context, identity, profile) {
  const claims = identity?.token;
  const uid = identity?.uid;
  const now = Math.floor(Date.now() / 1000);
  if (!context.app || !uid || uid.startsWith("kakao_") || uid.startsWith("naver_")
      || claims?.firebase?.sign_in_provider !== "password" || claims?.email_verified !== true
      || !Number.isInteger(claims.auth_time) || claims.auth_time > now || now - claims.auth_time > 300
      || !MEMBER.has(await context.roleOf(uid))) throw unavailable();
  const id = String(profile?.id ?? "");
  const account = profile?.kakao_account;
  if (!/^[1-9][0-9]{0,18}$/.test(id) || account?.is_email_valid !== true
      || account?.is_email_verified !== true || typeof account.email !== "string" || !account.email.trim()) throw unavailable();
  const current = await lookup(() => context.auth.getUser(uid));
  if (!current || current.disabled || !current.emailVerified || !current.email
      || current.email !== claims.email || current.email.trim().toLowerCase() !== account.email.trim().toLowerCase()
      || !current.providerData.some(item => item.providerId === "password")
      || current.providerData.some(item => item.providerId === PROVIDER)
      || await lookup(() => context.auth.getUser("kakao_" + id))
      || await context.roleOf("kakao_" + id) !== null
      || await lookup(() => context.auth.getUserByProviderUid(PROVIDER, id))) throw unavailable();
  return {eligible: true, subject: id};
}

async function verifyApp(accessToken, id, appId, request = fetch) {
  if (!/^[1-9][0-9]*$/.test(appId ?? "") || !/^[1-9][0-9]{0,18}$/.test(id)) throw unavailable();
  try {
    const response = await request("https://kapi.kakao.com/v1/user/access_token_info", {
      headers: {Authorization: "Bearer " + accessToken}, redirect: "error", signal: AbortSignal.timeout(6000),
    });
    const data = response.ok ? await response.json() : null;
    if (!data || !Number.isSafeInteger(data.id) || String(data.id) !== id
        || String(data.app_id) !== appId || !(data.expires_in > 0)) throw unavailable();
  } catch {
    throw unavailable();
  }
}

module.exports = {enabled, kakaoLoginRoute, checkKakaoLink, verifyApp};
