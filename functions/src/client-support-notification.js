// 앱의 환자·보호자 문의 항목과 이전에 접수한 분류를 함께 지원한다.
const labels = new Map([
  ["reservation", "예약 문의"],
  ["progress", "진행 문의"],
  ["report", "리포트·복약 문의"],
  ["settlement", "결제·정산 문의"],
  ["other", "기타 문의"],
  ["payment", "결제 문의"],
  ["account", "계정 문의"],
  ["emergency", "긴급 문의"],
]);

function clientSupportNotificationBody({category, title}) {
  const key = typeof category === "string" ? category.trim().toLowerCase() : "";
  const label = labels.get(key) ?? "고객센터 문의";
  const subject = typeof title === "string" ? title.trim() : "";
  return subject ? `${label}: ${subject}` : label;
}

module.exports = {clientSupportNotificationBody};
