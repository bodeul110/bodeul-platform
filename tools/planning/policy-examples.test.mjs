// 노션 검토안의 합성 예시다. 앱과 서버의 실제 요금·마감·송금에는 연결하지 않는다.
import assert from 'node:assert/strict';
import test from 'node:test';

const minute = 60_000;
const day = 24 * 60 * minute;
const kst = (date, time) => Date.parse(`${date}T${time}:00+09:00`);
const dateKey = (timestamp) => new Date(timestamp + 9 * 60 * minute).toISOString().slice(0, 10);

function bankDay(start, days, closures) {
  let cursor = start;
  while (days > 0) {
    cursor += day;
    const weekday = new Date(cursor + 9 * 60 * minute).getUTCDay();
    if (weekday !== 0 && weekday !== 6 && !closures.includes(dateKey(cursor))) days--;
  }
  return dateKey(cursor);
}

test('새 예약의 마감 정각은 제외하되 기존 예약의 은행 입금 정각은 포함한다', () => {
  const meeting = kst('2026-12-21', '15:00');
  const newBookingAllowed = (now) => now < meeting - 180 * minute;
  const depositDeadline = (notified) => Math.min(notified + day, meeting - 180 * minute);
  const noon = kst('2026-12-21', '12:00');
  assert.equal(newBookingAllowed(noon - 1), true);
  assert.equal(newBookingAllowed(noon), false);
  const due = depositDeadline(kst('2026-12-21', '09:00'));
  assert.equal(due, noon);
  assert.equal(noon <= due, true);
  assert.equal(noon + 1 <= due, false);
  assert.equal(depositDeadline(kst('2026-12-20', '07:36')), kst('2026-12-21', '07:36'));
});

test('미배정 연장에는 명시적인 응답이 있어야 하고 90분 전에는 끝난다', () => {
  const meeting = kst('2026-12-21', '15:00');
  const canWait = (now, consent) => now < meeting - 120 * minute
    || (consent === true && now < meeting - 90 * minute);
  assert.equal(canWait(kst('2026-12-21', '13:00'), undefined), false);
  assert.equal(canWait(kst('2026-12-21', '13:00'), false), false);
  assert.equal(canWait(kst('2026-12-21', '13:29'), true), true);
  assert.equal(canWait(kst('2026-12-21', '13:30'), true), false);
});

test('환자 미도착 대기는 예정 시각과 도착 시각 중 늦은 쪽부터 20분이다', () => {
  const at = (time) => kst('2026-12-21', time);
  const contactUntil = (arrival) => Math.max(at('15:00'), arrival) + 20 * minute;
  assert.equal(contactUntil(at('14:50')), at('15:20'));
  assert.equal(contactUntil(at('15:12')), at('15:32'));
});

test('초과요금은 보들 지연을 빼고 완료한 15분 단위만 센다. 동의와 한도를 따로 확인한다', () => {
  const reviewAmount = (minutes, serviceDelay, cause, consentLimit) => {
    if (consentLimit == null) return 0;
    const freeMinutes = cause === '이용자 요청' ? 120 : 135;
    const units = Math.floor(Math.max(0, minutes - serviceDelay - freeMinutes) / 15);
    const amount = units * 5_000;
    return amount > consentLimit ? '추가 동의 필요' : amount;
  };
  assert.equal(reviewAmount(160, 0, '병원', 10_000), 5_000);
  assert.equal(reviewAmount(160, 0, '이용자 요청', 10_000), 10_000);
  assert.equal(reviewAmount(160, 0, '원인 분리 불가', 10_000), 5_000);
  assert.equal(reviewAmount(160, 11, '병원', 10_000), 0);
  assert.equal(reviewAmount(160, 10, '병원', 10_000), 5_000);
  assert.equal(reviewAmount(160, 0, '이용자 요청', null), 0);
  assert.equal(reviewAmount(160, 0, '이용자 요청', 5_000), '추가 동의 필요');
});

test('매니저 정산은 고객 청구와 독립적으로 예약별 원 미만을 버린다', () => {
  const settlement = (minutes, outcome) => {
    if (outcome === '매니저 미출동') return 0;
    const earned = Math.floor(minutes * 16_000 / 60);
    return outcome === '현장 확인 완료' ? Math.max(16_000, earned) : earned;
  };
  assert.equal(settlement(120), 32_000);
  assert.equal(settlement(150), 40_000);
  assert.equal(settlement(1), 266);
  assert.equal(settlement(20, '현장 확인 완료'), 16_000);
  assert.equal(settlement(90, '현장 확인 완료'), 24_000);
  assert.equal(settlement(0, '매니저 미출동'), 0);
});

test('반환 기한은 접수일을 빼고 세고 수요일 은행 휴무는 다음 영업일로 넘긴다', () => {
  const received = kst('2026-12-18', '23:59');
  assert.equal(bankDay(received, 3, []), '2026-12-23');
  assert.equal(bankDay(received, 3, ['2026-12-21']), '2026-12-24');
  assert.equal(bankDay(kst('2026-12-16', '18:00'), 1, ['2026-12-17']), '2026-12-18');
  assert.equal(bankDay(kst('2026-12-19', '00:01'), 3, []), '2026-12-23');
});
