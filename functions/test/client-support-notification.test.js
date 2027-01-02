const test = require("node:test");
const assert = require("node:assert/strict");
const {clientSupportNotificationBody} = require("../src/client-support-notification");

test("고객센터 알림은 앱의 다섯 분류와 제목을 사용한다", () => {
  for (const [category, name] of [
    ["reservation", "예약 문의"], ["progress", "진행 문의"],
    ["report", "리포트·복약 문의"], ["settlement", "결제·정산 문의"], ["other", "기타 문의"],
  ]) {
    assert.equal(clientSupportNotificationBody({category, title: " 확인 요청 "}), `${name}: 확인 요청`);
  }
});

test("예전 분류는 유지하고 알 수 없는 값은 예약으로 표시하지 않는다", () => {
  for (const [category, label] of [
    [" PAYMENT ", "결제 문의"], ["REPORT", "리포트·복약 문의"],
    ["ACCOUNT", "계정 문의"], ["EMERGENCY", "긴급 문의"],
    ["unknown", "고객센터 문의"], [null, "고객센터 문의"],
  ]) {
    assert.equal(clientSupportNotificationBody({category, title: " "}), label);
  }
});
