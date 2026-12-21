# 예약 일정의 두 시각

[일정 선택](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-2183) · [미입력](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-2345) · [시간 역전](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-1959) · [저장 계약](../architecture/appointment-core-api.md#예약-시각)

- 작업 목적: 동행인을 만나는 시간과 실제 병원 예약 시간이 다를 때 환자와 보호자가 각각 확인한다.
- 선택한 방식: 같은 날짜에서 만남 → 병원 시각 순으로 확정한다. 기존 1분 단위 값은 5분 선택지에 추가해 보존한다. 달력·휠은 공통으로 쓰고, 보호자 작성 중에는 화면을 벗어나지 않는 보안 창을 사용한다.
- 대안: 기존 단일 시각을 두 칸에 복사하거나 고정 이동 시간을 더하면 실제로 입력하지 않은 시각이 만들어진다.
- 선택 이유: 현재 규모에서는 기존 정렬·알림·가격·배정 기준을 그대로 두고 별도 시각만 추가하면 과거 예약과 공존할 수 있다.
- 리스크: 서버가 먼저 배포되거나 롤백될 수 있다. 두 시각 전용 요청은 기존 경로로 재전송하지 않는다. 시간대나 자정 이후 예약을 지원하려면 날짜 선택과 SQL 제약을 함께 검토한다.

## 확인과 적용

1. 로컬 Android 빌드·릴리스 App Check와 단위 576건, Core API 665건을 확인했다. API 34 에뮬레이터에서 예약·수신함·화면 복귀 87건과 320dp 폭·글자 크기 130%의 선택·오류·보호자 작성 3건을 확인했다.
2. 격리 PostgreSQL 17에서 [보호자 예약 검사](../../core-api/src/test/java/com/bodeul/core/appointment/GuardianBookingTransactionPostgresTests.java) 61건과 보존 처리 3건을 실행했다. 승인 후 병원 시각 변경 차단, 종전 앱 수정, 데이터가 있는 [롤백](../../core-api/db/rollback/V30__remove_hospital_appointment_time.sql) 거부, 비어 있는 열의 제거·재적용을 포함한다.
3. 2026-12-21 [개발 DB 적용 이력](../architecture/database-migration-catalog.md#적용-상태-확인)과 [실기기 결과](../reports/2026-12-21-dev-v31-device.md)를 확인했다. 환자 예약의 두 시각을 각각 생성·수정한 뒤 앱 재실행 후에도 같은 값이 표시됐다. 보호자 승인·접수를 거치는 예약은 이번 실기기 검증에서 제외했다.
