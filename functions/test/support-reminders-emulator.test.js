const test = require("node:test");
const assert = require("node:assert/strict");
const {initializeApp, deleteApp} = require("firebase-admin/app");
const {getFirestore, Timestamp} = require("firebase-admin/firestore");
const {getMessaging} = require("firebase-admin/messaging");

const projectId = "demo-bodeul-reminders";
const day = 86_400_000;

test("문의 재알림은 24시간 지난 미확인 답변만 최대 세 번 발송하고 성공할 때만 기록한다", {
  skip: process.env.GCLOUD_PROJECT !== projectId,
}, async (t) => {
  assert.match(process.env.FIRESTORE_EMULATOR_HOST || "", /^127\.0\.0\.1:\d{1,5}$/);
  const app = initializeApp({projectId});
  const db = getFirestore(app);
  const requests = db.collection("clientSupportRequests");
  const person = db.doc("users/reminder-qa");
  const anchor = Date.now();
  const old = Timestamp.fromMillis(anchor - day);
  const early = Timestamp.fromMillis(anchor - day + 1);
  const rows = {
    first: {},
    third: {responseReminderCount: 2, responseReminderSentAt: old},
    recent: {respondedAt: early},
    interval: {responseReminderCount: 1, responseReminderSentAt: early},
    read: {responseReadByUser: true},
    empty: {responseText: "  "},
    max: {responseReminderCount: 3, responseReminderSentAt: old},
    pending: {status: "PENDING"},
    missing: {userId: "no-user"},
    failed: {},
  };
  const attempts = [];
  // 반드시 테스트 더블을 먼저 연결한다. 실제 토큰이나 외부 FCM을 사용하지 않는다.
  t.mock.method(getMessaging(app), "sendEachForMulticast", async (message) => {
    const id = message.data.supportRequestId;
    assert.deepEqual(message.tokens, ["fake-device"]);
    assert.equal(message.data.type, "client_support_answered");
    assert.equal(message.notification.body, "기타 문의: 합성 문의");
    assert.equal(message.notification.title, id === "new-reply" ?
      "문의 답변이 도착했습니다" : "문의 답변을 아직 확인하지 않았습니다");
    assert.deepEqual(message.android.notification, {channelId: "clientSupportUpdates", visibility: "private"});
    attempts.push(id);
    const ok = id !== "failed";
    return {successCount: Number(ok), failureCount: Number(!ok), responses: [{success: ok}]};
  });
  const {notifyClientSupportAnswered, sendClientSupportAnswerReminders} = require("../src/notifications");
  let initialized = false;
  try {
    assert.ok((await requests.limit(1).get()).empty, "비어 있는 전용 에뮬레이터가 필요합니다.");
    const batch = db.batch().create(person, {notificationTokens: ["fake-device"]});
    for (const [key, delta] of Object.entries(rows)) {
      batch.create(requests.doc(key), {
        status: "ANSWERED", category: "other", title: "합성 문의", userId: person.id,
        responseText: "합성 답변", respondedAt: old, responseReadByUser: false,
        responseReminderCount: 0, ...delta,
      });
    }
    await batch.commit();
    initialized = true;
    const answered = await requests.doc("first").get();
    const reply = (before) => notifyClientSupportAnswered.run({
      params: {supportRequestId: "new-reply"},
      data: {before, after: answered},
    });
    await reply({exists: true, data: () => ({status: "PENDING"})});
    await reply(answered);
    assert.deepEqual(attempts, ["new-reply"]);
    attempts.length = 0;
    t.mock.method(Date, "now", () => anchor);
    await sendClientSupportAnswerReminders.run({});
    assert.deepEqual(attempts.sort(), ["failed", "first", "third"]);
    for (const doc of (await requests.get()).docs) {
      const succeeded = ["first", "third"].includes(doc.id);
      const previous = rows[doc.id];
      assert.equal(doc.get("responseReminderCount"), (previous.responseReminderCount ?? 0) + Number(succeeded));
      if (succeeded) {
        assert.ok(doc.get("responseReminderSentAt") instanceof Timestamp);
        assert.equal(doc.get("updatedAt").toMillis(), doc.get("responseReminderSentAt").toMillis());
      } else {
        assert.equal(doc.get("responseReminderSentAt")?.toMillis(), previous.responseReminderSentAt?.toMillis());
        assert.equal(doc.get("updatedAt"), undefined);
      }
    }
    attempts.length = 0;
    await sendClientSupportAnswerReminders.run({});
    assert.deepEqual(attempts, ["failed"]);
  } finally {
    try {
      if (initialized) {
        const cleanup = db.batch().delete(person);
        for (const key of Object.keys(rows)) cleanup.delete(requests.doc(key));
        await cleanup.commit();
      }
    } finally {
      await deleteApp(app);
    }
  }
});
