# 매칭 후 결제 개발 검증

- 작업 목적: [카드 신청 완료](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-7289)와 [무통장입금 신청 완료](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-7467)를 구분하고, 매칭 전에는 어느 쪽도 결제 완료로 표시하지 않는다.
- 선택한 방식: 개발용 환자 신청만 별도 상태로 접수한다. 매니저의 신청과 카드 모의 처리는 한 트랜잭션이고, 무통장은 [입금대기](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-17255) 3시간 동안 일정을 임시로 잡는다. 모의 입금 확인 전에는 세션과 환자 조회 권한을 만들지 않는다.
- 대안: 기존 입금 확인 조건을 풀거나 화면에서 결제 성공만 표시하는 방법은 실제 원장과 개발용 상태를 구분할 수 없어 쓰지 않는다.
- 선택 이유: 현재 MVP는 매니저 직접 매칭과 기존 관리자 배정을 함께 쓴다. 미납·중복 배정을 막는 기존 계약은 유지하고, 별도 개발 건은 실제 카드 승인·송금·환불·정산과 분리한다.
- 리스크: 실제 과금, 운영 계좌, 운영 배포는 범위 밖이다. 3시간은 완성본을 따르는 개발용 기한이며 기존 입금 원장이나 [기획 검토안](../planning/policy-review-2026-12-21.md)을 변경하지 않는다. 피그마의 예시 금액·계좌번호는 복사하지 않는다.

## 사용자 흐름

| 시점 | 카드 | 무통장입금 |
| --- | --- | --- |
| 환자가 신청 | 매칭 후 모의 결제할 견적을 확인한다. | 매칭 후 모의 입금할 견적을 확인한다. |
| 매칭 전 | `PREVIEW_MATCHING` · 실제 결제 없음 | 동일. 기존 입금 원장에 행을 생성하지 않는다. |
| 승인된 매니저가 직접 수락 | `PREVIEW_CARD_SIMULATED`와 배정·세션·감사 이력이 함께 확정된다. | `PREVIEW_DEPOSIT_DUE`. 매니저의 해당 일정을 잡아 두지만 정식 배정, 환자 정보 조회, 동행 시작은 불가하다. |
| 입금 대기 | 해당 없음 | 환자 본인이 예약 상세에서 금액·기한을 확인하고 **모의 입금 확인**을 누른 뒤 한 번 더 확인한다. 서버가 버전·금액·매니저 자격·일정을 다시 확인해야 `PREVIEW_DEPOSIT_SIMULATED`로 배정된다. |

- 신청 시점부터 최대 48시간, 무통장 수락 시점부터 최대 3시간이다. 두 기한 모두 만남 시각을 넘기지 않는다. 기한은 서버가 정하고 앱은 한국 시각으로 보여 준다. 수정으로 매칭 기한을 연장하지 않는다.
- 만료는 조회 시점에 계산한다. API는 `CANCELED` · `PREVIEW_EXPIRED`로 응답하고, 목록·수락·입금 확인에서 제외하며, 겹치는 일정의 임시 점유도 풀린다. 별도 정리 작업으로 원본 행을 지우거나 DB의 `REQUESTED`를 일괄 갱신하지 않는다. DB를 직접 읽는 관리자 웹의 만료 표시는 이 경로에 포함되지 않는다.
- 미입금 중 취소는 가능하나 예약 내용 수정은 차단한다. 기존 일반 예약의 관리자 배정과 입금 원장은 유지한다. 모의 결제는 **직접 매칭 전용**이며 관리자 웹에서 입금이나 환불을 처리하지 않는다.

## 개발에서 켜는 조건

1. 격리된 개발 DB에 [V33](../../core-api/src/main/resources/db/migration/V33__preview_after_match_payment.sql)을 적용한다. [되돌리기](../../core-api/db/rollback/V33__remove_preview_after_match_payment.sql)는 모의 예약이 남아 있으면 중단한다. 먼저 앱의 신규 신청을 끄고, 남은 대기 건을 확인한 뒤 서버 옵션을 끈다. 저장된 예약을 임의로 삭제하지 않는다.
2. Core API는 `preview`(그룹에 `database` 포함), `FIREBASE_PROJECT_ID=bodeul-dev`, 직접 매칭 활성화, `BODEUL_MATCH_PAYMENT_PREVIEW_ENABLED=true`가 필요하다. [Preview 워크플로](../../.github/workflows/core-api-preview-deploy.yml)의 환경은 `core-api-preview`이며 옵션 기본값은 `false`다. 운영 프로필을 섞어도 모의 결제 경로는 열리지 않는다.
3. 개발 API·Firebase와 App Check가 구성된 앱에서 `.\gradlew.bat assembleDebug -PbodeulMatchPaymentPreviewEnabled=true --console=plain`으로 빌드한다. 기본 빌드와 릴리스는 모의 신청·입금 확인을 열지 않는다. 모의 신청 전용 경로에 실패해도 기존 결제 경로로 전환하지 않는다.

## API 계약

모든 변경 요청에 Firebase 인증과 App Check가 필요하다. 실계좌·카드번호·외부 결제 토큰은 받지 않는다.

- `POST /api/appointments/match-payment-preview`: 환자 본인의 두 시각·견적 확인 신청. 기존 생성과 같은 `clientRequestId`를 재사용해도 일반 예약으로 바뀌지 않는다.
- `POST /api/appointments/manager-matches/{id}`: 목록에서 확인한 버전으로 수락한다. 무통장은 `depositPending: true`, `sessionId: null`을 반환하며 확정 전 상세를 요청하지 않는다.
- `GET /api/appointments/{id}`: 환자에게 기한이 남은 경우에만 `previewPaymentUntil`을 전달한다. 일반 예약은 이 필드 없이 기존 응답을 유지한다.
- `POST /api/appointments/match-payment-preview/{id}/deposit`: 화면에 보인 `version`과 `expectedFinalPrice`만 보낸다. 응답의 예약 ID를 확인한 뒤 다시 조회한다. 중복 확인으로 세션을 추가 생성하지 않는다.

[검증 결과와 범위](../reports/2026-12-22-after-match-payment-preview.md)
