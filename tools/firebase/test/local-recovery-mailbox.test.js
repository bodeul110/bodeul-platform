const test = require("node:test");
const assert = require("node:assert/strict");
const { mailbox } = require("../local-recovery-mailbox");
const email = "sample@example.invalid";

test("가상 메일만 허용하고 발급 응답으로 인증값을 노출하지 않는다", async () => {
  let issued = 0;
  const box = mailbox(async () => ++issued);
  assert.equal((await box.request("sample@example.com")).error, "address");
  const first = await box.request(email);
  assert.deepEqual(Object.keys(first), ["session"]);
  assert.match(box.read(email), /^[0-9]{6}$/);
  assert.equal((await box.request(email)).error, "limited");
  assert.equal(issued, 1);
});

test("다시 받으면 이전 요청을 무효화하고 주소와 세션을 함께 확인한다", async () => {
  let now = 0;
  const box = mailbox(async () => "sample-action", () => now);
  const first = await box.request(email);
  const before = box.read(email);
  now += 30000;
  const next = await box.request(email);
  const code = box.read(email);
  assert.notEqual(code, before);
  assert.equal(box.verify(email, first.session, before).error, "expired");
  assert.equal(box.verify("other@example.invalid", next.session, code).error, "expired");
  assert.equal(box.verify(email, next.session, before).error, "wrong");
  assert.equal(box.verify(email, next.session, code).action, "sample-action");
  assert.equal(box.verify(email, next.session, code).error, "expired");
  assert.equal(box.read(email), undefined);
});

test("3분 경과, 5회 오입력, 발급 실패로 끝난 요청을 재사용하지 않는다", async () => {
  let now = 0;
  const box = mailbox(async () => "sample-action", () => now);
  const first = await box.request(email);
  const code = box.read(email);
  now += 180000;
  assert.equal(box.verify(email, first.session, code).error, "expired");
  const next = await box.request(email);
  const current = box.read(email);
  for (let i = 0; i < 5; ++i) box.verify(email, next.session, "-");
  assert.equal(box.verify(email, next.session, current).error, "expired");
  const broken = mailbox(async () => { throw new Error(); });
  assert.equal((await broken.request(email)).error, "unavailable");
  assert.equal(broken.read(email), undefined);
});
