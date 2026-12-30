# 개발용 환자 위치 공유

- 작업 목적: 진행 중인 동행에서 환자가 직접 동의한 동안에만 지정한 보호자에게 최근 위치 한 건을 제공한다.
- 선택한 방식: 개발 Preview에서 전용 API와 V35를 사용한다. 환자·보호자의 기존 예약별 공유 동의와 환자의 별도 위치 시작 동의를 모두 요구한다.
- 대안: 매니저 좌표를 전달하는 기존 경로를 다시 켜거나, 일반 채팅에 좌표를 남기는 방법은 사용하지 않는다.
- 선택 이유: 현재 규모에서는 보호자 한 명이 최신 지점만 읽으면 된다. 이동 경로를 축적하거나 주소를 알림으로 전달하지 않아도 된다.
- 리스크: 네트워크가 끊기면 중단 요청이 실패할 수 있다. 전송이 2분 끊기면 조회·갱신이 막히며, 별도 시작 동의 전에는 복구하지 않는다. 운영 배포 및 실제 환자 위치 수집은 범위 밖이다.

## 사용 조건

1. [DB 변경](../../.github/workflows/core-api-migration.yml)에서 `dev`·`preview` 및 개발 DB를 확인하고 [V35](../../core-api/src/main/resources/db/migration/V35__patient_location_preview.sql) **최초** 실행 시 `enable_patient_location_preview=true`를 선택한다. 기본은 꺼짐이며, 이미 적용한 V35를 재실행해도 설정을 바꾸지 않는다.
2. [개발 배포](../../.github/workflows/core-api-preview-deploy.yml)도 `enable_patient_location_preview=true`로 실행한다. 자동 배포에서는 `BODEUL_PATIENT_LOCATION_PREVIEW_ENABLED` 변수가 `true`인 경우에만 유지한다. 매니저 위치 옵션은 켜지 않는다. API는 개발용 Firebase 프로젝트와 번호가 일치하는 `preview`·`database`에서만 제공하고 `production`이 섞이면 제외한다.
3. 보호자가 연결된 예약에서 성인 환자가 예약·위치 범위에 동의한다. 매니저가 동행을 시작해 예약이 `IN_PROGRESS`, 세션이 `MEETING`·`WAITING`·`IN_TREATMENT`·`PAYMENT` 중 하나여야 한다. 기존 동의나 위치 권한만으로 수집을 시작하지 않는다.

## API

기본 경로는 `/api/companion-sessions/{sessionId}/patient-location`이다. 모든 호출에서 Firebase 사용자와 App Check를 검증하고, 응답은 `no-store`다. 매니저와 무관한 보호자는 접근할 수 없다.

| 요청 | 조건과 동작 |
|---|---|
| POST `/consent` | 환자가 직접 `{"consent":true}`로 시작한다. 공유 회차 ID는 환자에게만 보인다. |
| POST 기본 경로 | 환자가 현재 회차의 `shareId`, `latitude`, `longitude`, `capturedAt`(UTC)을 보낸다. 60초 넘은 좌표나 5초를 넘는 미래 시각은 거부한다. 중단·재시작을 포함해 서버 수신 시각 기준 60초에 한 번만 반영한다. |
| GET 기본 경로 | 환자 또는 해당 보호자만 `sharing`, 최신 좌표, 측정 시각과 `expiresAt`을 받는다. 이력·주소·지도 경로는 수집하지 않는다. |
| DELETE 기본 경로 | 환자가 즉시 중단하고 좌표를 지운다. 종료·철회 뒤에도 반복 호출할 수 있다. |

동의 변경·철회, 예약 취소, 동행 종료, DB 위치 설정 해제는 같은 트랜잭션 안에서 좌표를 지운다. 만료 시각을 넘기면 요청 처리 자체가 만료를 판정한다. 실행 중인 Core는 매분 만료 자료를 지우지만 인스턴스가 모두 멈춘 동안 실제 삭제는 지연될 수 있다. 24시간 이내 삭제 보장과 백그라운드 수집은 운영 검증에 포함되지 않았다. 기존 매니저 위치 API·Realtime·관리자 웹에 환자 위치를 노출하지 않는다.

## 검증과 복구

- Core `check`: 743건 통과, 별도 환경 필요 5건 제외. 개발 DB 설정만 켰을 때, 운영 프로필 혼합, App Check 누락, 비환자 전송을 검사했다.
- 격리 PostgreSQL 17에서 V1~35 Flyway 적용 및 개발 설정을 확인했다. [DB 검사](../../core-api/db/verification/verify_patient_location_migration.sh)는 기본 꺼짐, 빈 DB 롤백, 합성 좌표로 권한·중복·주기·만료·철회·취소·종료를 검증한다. 실제 기기 좌표나 운영 데이터는 사용하지 않았다.
- 중단 시 진행 중인 공유를 먼저 종료하고 개발 DB의 위치 동의 설정을 끈 후 서버 옵션을 제거한다. [구조 롤백](../../core-api/db/rollback/V35__remove_patient_location_preview.sql)은 설정이나 미철회 위치 동의, 시작 이력이 남아 있으면 중단한다. 이력을 삭제해 강제 진행하지 않는다.
