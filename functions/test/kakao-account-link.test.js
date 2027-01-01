const test = require("node:test");
const assert = require("node:assert/strict");
const {enabled, kakaoLoginRoute, checkKakaoLink, verifyApp} = require("../src/kakao-account-link");

function fixture() {
  const identity = {uid: "member", token: {email: "member@example.test", email_verified: true,
    auth_time: Math.floor(Date.now() / 1000), firebase: {sign_in_provider: "password"}}};
  const profile = {id: 42, kakao_account: {email: "MEMBER@example.test", is_email_valid: true, is_email_verified: true}};
  const current = {uid: identity.uid, email: identity.token.email, emailVerified: true, providerData: [{providerId: "password"}]};
  const users = new Map([[current.uid, current]]);
  const roles = new Map([[current.uid, "MANAGER"]]);
  function find(user) {
    if (!user) throw Object.assign(new Error("조회"), {code: "auth/user-not-found"});
    return user;
  }
  const context = {
    app: {appId: "test"}, role: "MANAGER", roleOf: async uid => roles.get(uid) ?? null,
    auth: {getUser: async uid => find(users.get(uid)), getUserByProviderUid: async (provider, uid) =>
      find([...users.values()].find(user => user.providerData.some(p => p.providerId === provider && p.uid === uid)))},
  };
  return {context, current, users, identity, roles, profile, check: () => checkKakaoLink(context, identity, profile)};
}

test("관리자가 명시한 개발 프로젝트의 공급자만 활성화한다", () => {
  const env = {GCLOUD_PROJECT: "bodeul-dev", BODEUL_KAKAO_OIDC_LINKS: "true"};
  assert.equal(enabled(env), true);
  assert.equal(enabled({...env, GCLOUD_PROJECT: "bodeul-prod-110"}), false);
  assert.equal(enabled({...env, BODEUL_KAKAO_OIDC_LINKS: "1"}), false);
});

test("카카오 사용자·앱·만료가 모두 일치해야 연결을 진행한다", async () => {
  const ok = {id: 42, app_id: 12, expires_in: 300};
  const check = data => verifyApp("test", "42", "12", async () => ({ok: true, json: async () => data}));
  await check(ok);
  for (const data of [{...ok, id: 40}, {...ok, app_id: 1}, {...ok, expires_in: 0}, {}]) {
    await assert.rejects(check(data), {code: "failed-precondition"});
  }
});

test("연결 전에는 단독 로그인을 유지하고 연동 후에는 Firebase 제공자만 지정한다", async () => {
  const {context, current, check} = fixture();
  assert.equal(await kakaoLoginRoute(context, "42"), null);
  assert.deepEqual(await check(), {eligible: true, subject: "42"});
  current.providerData.push({providerId: "oidc.kakao", uid: "42"});
  assert.deepEqual(await kakaoLoginRoute(context, "42"), {linkedProvider: "oidc.kakao", subject: "42"});
  await assert.rejects(check());
  for (const replacement of [{app: null}, {role: "PATIENT"}, {role: "ADMIN"}]) {
    await assert.rejects(kakaoLoginRoute({...context, ...replacement}, "42"));
  }
  current.disabled = true;
  await assert.rejects(kakaoLoginRoute(context, "42"));
});

test("본인 인증·다른 회원·가입 이력·조회 장애는 모두 연결 거절로 끝난다", async () => {
  const conditions = [
    f => f.context.app = null,
    f => f.current.emailVerified = false,
    f => f.identity.token.firebase.sign_in_provider = "custom",
    f => f.identity.token.auth_time -= 301,
    f => f.identity.token.email = "other@example.test",
    f => f.profile.kakao_account.is_email_verified = false,
    f => f.profile.kakao_account.email = "other@example.test",
    f => f.roles.set("member", "ADMIN"),
    f => f.users.set("kakao_42", {providerData: []}),
    f => f.roles.set("kakao_42", "MANAGER"),
    f => f.users.set("other", {providerData: [{providerId: "oidc.kakao", uid: "42"}]}),
    f => f.context.auth.getUserByProviderUid = async () => { throw new Error("조회 장애"); },
  ];
  for (const change of conditions) {
    const f = fixture();
    change(f);
    await assert.rejects(f.check());
  }
});
