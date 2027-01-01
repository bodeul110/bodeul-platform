# 매니저 직접 매칭

[매칭 목록](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-8430) → [상세](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-9594) → [매칭 완료](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-21591) 또는 [다른 매니저에게 배정](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-21639). [#555](https://github.com/bodeul110/bodeul-platform/issues/555)의 직접 매칭 범위다.

## 설계 판단

- 작업 목적: 심사가 끝난 매니저가 자신의 계정으로 동행을 맡고 기존 관리자 배정도 계속 사용할 수 있게 한다.
- 선택한 방식: Core API가 매니저 자격을 재확인한다. 별도 DB 함수가 [관리자 배정](appointment-assignment-race.md)과 같은 예약 행을 잠그고 예약 버전, 상태, 결제, 가이드와 일정을 확인한 뒤 한 트랜잭션으로 세션과 감사 기록을 남긴다.
- 대안: 앱에 관리자 함수를 허용하거나, 신청 대기열과 별도 선발 절차를 둘 수 있다.
- 선택 이유: 시안의 결과는 즉시 확정 또는 실패다. 현재 예약 단위 잠금과 세션의 유일성 제약으로 중복 확정을 막을 수 있다. 별도의 선발 순위나 관리자 대리 계정은 만들지 않는다.
- 리스크: 미배정 목록에서 연락처나 건강 정보가 노출되면 회수하기 어렵다. 배정 전에는 병원 가이드에 등록된 병원명과 일정만 제공하고, 배정 후에만 기존 예약 조회의 권한과 정보 제공 기간을 따른다.

## 화면과 정보 공개 범위

| 흐름 | 동작 |
| --- | --- |
| 목록·[달력](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-8502)·[선택일](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-8711) | 미배정 건을 한국 시각의 만남 일시순으로 최대 100건 표시한다. 날짜별 점은 최대 5개, 접근성 설명은 실제 건수다. [매칭내역](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-9445)에는 관리자 배정과 직접 매칭이 모두 표시된다. |
| [지역](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-15803)·[동행 날짜](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-15956)·[만남시간](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-16292) | 현재 불러온 일정에서 필터를 적용한다. 앱이 조회한 병원 주소로 지역을 구분하고, 미확인 지역은 분리한다. 시간은 진료 시각이 아닌 만남 시각이다. 적용하지 않고 닫으면 기존 조건을 유지한다. |
| 신청 전 상세·[위치보기](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-21510) | 공개된 병원명과 두 시각을 표시한다. [카카오 병원 검색](../architecture/kakao-local-core-api.md) 후보 중 같은 이름이 하나일 때만 위치를 표시한다. 환자 주소나 실제 만남 지점은 쓰지 않는다. |
| 확정 후 상세·[전달사항](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-15774) | 예약·세션 번호를 확인한 뒤 본인 배정 건을 다시 조회한다. 이름·연락처·진료과·만남 장소·주의사항과 상태·복약 메모는 그 조회가 허용한 항목만 표시한다. 승인 응답이 끊기면 실패로 단정하거나 재신청하지 않고 내역 확인으로 연결한다. |

[매니저 상세와 맞춤형 필터](manager-profile-and-match-filters.md): 개발 검수에서는 같은 항목 안에서 지역·날짜를 여러 개 고를 수 있다. 성별·나이는 V36의 가상 예약 정보로 서버에서만 판별한다. 배정 전 환자 정보와 개별 후기는 앱에 반환하지 않으며 매니저 성별 선호를 환자 성별로 쓰지 않는다.

## 배정 계약

- [Core API](../../core-api/src/main/java/com/bodeul/core/appointment/ManagerMatchController.java)의 두 요청 모두 Firebase 로그인과 App Check가 필요하다. 매번 PostgreSQL 매니저 역할, 활성 계정, 심사 승인 상태를 확인한다. 승인 조회에 실패하면 배정하지 않는다.
- `GET /api/appointments/manager-matches`는 `offers`에 예약 ID·버전, 가이드의 병원명, 만남 일시와 선택 진료 일시만 반환한다. 이름·연락처·진료과·좌표·메모는 포함하지 않는다.
- `POST /api/appointments/manager-matches/{appointmentId}`는 `{"version": 2}`처럼 조회한 버전 하나만 받는다. 신청자는 인증에서 결정한다. 확정 응답에는 `appointmentId`와 `sessionId`만 담는다. 같은 매니저가 같은 버전으로 재전송한 경우 직접 신청 결과가 아직 준비 상태일 때만 같은 세션을 반환한다.
- 다른 매니저가 선점한 경우 `match_taken`, 예약 버전 변경은 `appointment_version_conflict`, 그 밖에 신청할 수 없어진 경우 `match_unavailable`로 구분한다(HTTP 409). 해당 건의 환자 상세는 호출하지 않는다.

[DB V32](../../core-api/src/main/resources/db/migration/V32__enable_manager_direct_matching.sql)는 미래의 미배정 요청 중 환자가 연결되어 있고 같은 병원·진료과의 단계 가이드가 있는 건만 허용한다. 환자·신청자·보호자 본인, 기존 세션이 있는 건은 제외한다. 매니저 성별 조건을 검증할 기준이 없는 건은 관리자 배정으로 남긴다. 직접 신청 시 기존 배정·진행 중 일정과의 겹침도 검사한다. 만남부터 2시간과 진료 시각 중 더 늦은 시점까지를 기본 구간으로 잡으며 실제 종료 시각을 정하는 규칙은 아니다.

일반 예약은 현장 결제 후불, 카드·간편결제 승인, 계좌이체 입금 확인이 끝난 건만 받는다. [매칭 후 모의 결제](after-match-payment-preview.md)는 V33을 적용하고 개발 옵션을 켠 환자 예약에만 별도 상태를 쓴다. 무통장은 모의 입금 확인 전까지 동행을 시작할 수 없다. 관리자 배정 함수와 관리자 웹의 호출 계약은 변경하지 않는다. 감사 이력의 `assignment_source`는 기존·신규 관리자 배정이면 `ADMIN`, 본인 직접 매칭이면 `MANAGER`다. 후자만 관리자 ID가 비어 있고 담당 매니저가 행위자다. 감사 내역을 읽는 도구는 두 경우를 구분해야 한다.

## 개발 반영 순서

1. 승인된 개발 DB 마이그레이션 절차로 V32를 먼저 적용한다. [기존 관리자 배정](appointment-assignment-race.md)과 동일 예약 경쟁 시 한 세션만 생기는지 확인한다.
2. 개발 Core API의 `database,preview` 프로필에서 사용한다. Preview는 기본 활성, 그 외는 기본 비활성이다. 중단은 `BODEUL_MANAGER_MATCHING_ENABLED=false`로 한다. 개발 앱의 Core API 경로만 직접 매칭을 열며 릴리스는 기존 배정 내역을 유지한다.
3. 개발용 합성 예약과 승인 매니저로 병원 지도 → 직접 매칭 → 배정 내역 → 동행 시작을 확인한다. 별도 예약은 관리자 웹에서 배정해 같은 경로로 진입하는지 확인한다. 미승인 계정·다른 매니저에게 상세가 보이면 중단한다.
4. 되돌릴 때는 직접 신청을 먼저 끈다. [V32 복구 SQL](../../core-api/db/rollback/V32__remove_manager_direct_matching.sql)은 직접 매칭 이력이 한 건이라도 있으면 중단된다. 이력을 지우거나 관리자가 배정한 것으로 바꾸지 않는다. DDL 복구만으로 Flyway 이력이 되돌아가지 않으므로 재적용 전 [마이그레이션 이력](../architecture/database-migration-catalog.md)을 대조한다.

## 로컬 검증 (2026-12-21)

| 범위 | 결과 |
| --- | --- |
| Android | Debug 앱·검증 APK 빌드, 릴리스 App Check 구성, 단위 테스트 590건, 개발·운영 API와 Realtime 뒤바뀜 방지 4건 통과 |
| [화면 검사](../../app/src/androidTestDebug/java/com/example/bodeul/debug/ManagerDirectMatchTest.java) | 합성 데이터로 API 34 일반 화면 직접 매칭 8건·기존 홈 19건 통과. API 30 작은 화면은 직접 매칭 8건을 기본 글자 크기와 130%에서 각각 통과 |
| [Core API](../../core-api/src/test/java/com/bodeul/core/appointment/ManagerMatchApiIntegrationTests.java) | `check` 694건 통과. 인증과 심사 상태, 잘못된 버전·신청자 지정, 승인 취소, 조회 불가, 필드 제한, 충돌 응답을 각 계층에서 확인 |
| [배정 경합](appointment-assignment-race.md) | PostgreSQL 17.12 일회용 DB, V32 적용 후 84건 통과. 동시 요청 8개 조합, 같은 매니저의 일정 중복, 기존 관리자 이력 보존, 이력이 있는 경우 롤백 거부 포함 |
| 관리자 웹 | 별도 저장소의 배정 후보·배정 처리·표시 정보 테스트 28건 통과. 웹 소스 변경 없음 |
| Android Lint | `lintDebug` 실패. 변경 전 `dev@846321f2`와 같은 기존 오류 25건이며 직접 매칭 파일에는 오류·경고 없음 |

## 개발 환경 검증 (2026-12-22)

[개발 DB V32·Preview·실기기 결과](../reports/2026-12-22-dev-v32-device.md)에서 직접 매칭과 관리자 배정 모두 동행 시작부터 환자 리포트 조회까지 확인했다. 일정 변경 후 재조회, 같은 신청의 재전송, 관리자 중복 배정 거절과 배정 전·후 정보 공개 범위를 대조했다. 실제 병원 지도는 합성 예약과 분리해 확인했다. 운영에는 적용하지 않았다.
