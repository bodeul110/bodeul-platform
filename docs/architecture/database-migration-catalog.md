# PostgreSQL Migration 목록

아래의 적용 이력은 각 점검 당시의 기록이다. V37은 격리한 PostgreSQL에서 검증했으며 공용 개발 DB나 운영 DB에는 이번 작업으로 적용하지 않았다.

DDL의 원본은 메인 저장소의 [Flyway migration](../../core-api/src/main/resources/db/migration/)이다. 관리자 웹은 같은 계약을 사용하지만 migration을 중복 소유하지 않는다. 아래 버전은 **저장소에 있는 코드**이며 개발·운영 DB에 전부 적용됐다는 뜻이 아니다.

| 버전 | 변경 |
| --- | --- |
| V1 | Firebase UID와 업무 사용자·역할 연결 |
| V2 | 병원 가이드 |
| V3 | 예약 요청 read model |
| V4 | 예약 운영 원본과 쓰기 경계 |
| V5 | 동행 세션·리포트·후속 처리 |
| V6 | Core 동행 쓰기 |
| V7 | Core 예약 후속 처리 쓰기 |
| V8 | 채팅·읽음·위치·첨부 메타데이터 |
| V9 | 읽음 FK 인덱스 |
| V10 | Realtime 변경 Broadcast |
| V11 | 최소 권한 Broadcast 발행 함수 |
| V12 | 동행 실시간 상태 PostgreSQL 이전 |
| V13 | 파기 job·첨부 삭제 claim·집계 |
| V14 | 생성 시점 병원 가이드 snapshot 고정 |
| V15 | 삭제 실행 없는 계정 영향도 집계 |
| V16 | 문진 전 확인 |
| V17 | 성인 환자 보호자 정보공유 동의 |
| V18 | 현장 종료 `CARE_ENDED`와 최종 완료 `COMPLETED` 분리 |
| V19 | 예약 공개 코드 |
| V20 | 관리자 세부 역할·접근 감사 |
| V21 | 가이드 영상 메타데이터 검증 |
| V22 | 무통장입금 상세 원장·이벤트·제한 전이 함수 |
| V23 | 관리자 무통장입금 조회 함수 |
| V24 | 보호자 예약 생성 승인 최신 상태·추가 전용 감사 |
| V25 | 보호자 기준 예약 승인 감사 집계 인덱스 |
| V26 | 보호자 예약 원문 전달 저장소·불변 요청 키·만료 원문 파기 함수 |
| V27 | 보호자 예약 원문 파기 작업의 확인 여부와 후보·파기·잔여 건수 기록 |
| V28 | 진료 녹음 리포트 초안과 분석 작업(`voice_report_drafts`). [개발 V27 → V28 실행](https://github.com/bodeul110/bodeul-platform/actions/runs/48965815633) |
| V29 | 환자 최종 확인과 종료·리포트 전달사항. 개발 DB 적용·실기기 검증 |
| V30 | 만남과 별도인 병원 예약 시각. 개발 DB 적용·실기기 검증 |
| V31 | 환자 본인의 완료 예약 세 항목 별점. 개발 DB 적용·실기기 검증 |
| V32 | [매니저 직접 매칭](../design/manager-direct-matching.md) 목록·수락 함수와 배정 주체 구분. [개발 DB 적용·실기기 검증](../reports/2026-12-22-dev-v32-device.md) |
| V33 | [매칭 후 모의 결제](../design/after-match-payment-preview.md)와 입금 대기 |
| V34 | [이메일 비밀번호 재설정](../../core-api/src/main/resources/db/migration/V34__email_password_recovery.sql) 인증 요청 |
| V35 | [환자 위치 공유 검수](../../core-api/src/main/resources/db/migration/V35__patient_location_preview.sql) |
| V36 | [환자 예약 추가 정보](../design/booking-care-preview.md) |
| V37 | [매니저 자기소개·동행온도와 매칭 필터](../design/manager-profile-and-match-filters.md). [적용](../../core-api/src/main/resources/db/migration/V37__preview_manager_profiles_and_filters.sql) · [전용 롤백](../../core-api/db/rollback/V37__remove_preview_manager_profiles_and_filters.sql) |

## 적용 상태 확인

- 대상 프로젝트와 DB를 먼저 식별하고 `flyway_schema_history`의 성공 버전을 읽기 전용으로 확인한다. 앱 commit, migration 소스 버전과 실제 DB 버전을 별도로 기록한다.
- **개발 DB**: 2026년 12월 21일 [V31 → V32 적용](https://github.com/bodeul110/bodeul-platform/actions/runs/50825714456) 후 V1~V32의 파일명·체크섬이 `dev@d4b7d79a`와 일치했고 실패 이력은 0건이었다. [기존 85행 대조와 매칭 실기기 검증](../reports/2026-12-22-dev-v32-device.md)에서 두 배정 경로를 확인했다.
- **이전 개발 기록**: 2026년 12월 21일 [V28 → V31 적용](https://github.com/bodeul110/bodeul-platform/actions/runs/50796358936) 후 V1~V31의 파일명·체크섬이 `dev@db5f0be9`와 일치하고 실패 이력은 0건이었다. [기존 데이터 대조와 Android 실기기 검증](../reports/2026-12-21-dev-v31-device.md)을 같은 개발 환경에서 진행했다.
- **이전 개발 기록**: 2026년 11월 26일 [V24~V27 적용](https://github.com/bodeul110/bodeul-platform/actions/runs/45780906057) 후 V1~V27의 파일명·체크섬 27개가 `dev@7cca1db7`과 일치했다. [#419 검증 기록](https://github.com/bodeul110/bodeul-platform/issues/419#issuecomment-7186341012)에서 역할별 테이블 권한 189개, 함수 실행 권한 27개와 실제 로그인 역할의 상속 권한을 확인할 수 있다.
- **운영 DB**: [9월 27일 실행 기록](../reports/dev-production-separation-2026-09-27.md)은 당시 V23·실패 이력 0건, 운영 V16~V23 적용(`36310121342`)과 V23 백업·격리 복원(`36316057495`)을 확인한 결과다. 이후 운영 DB의 V24~V32 적용 여부는 이번 확인 범위 밖이다.
- V24는 [#419 저장 기반](guardian-booking-approval-storage.md) 후속이다. 코드 추가나 CI 격리 DB 검증을 실제 DEV·production 적용으로 기록하지 않는다.
- V25는 [#477 API 연결](guardian-booking-api.md#감사-집계-인덱스)의 보호자 감사 집계를 지원한다. V24 checksum은 유지하며 rollback은 새 인덱스만 제거한다.
- V26은 [원문 전달 API](guardian-booking-api.md#서버-원문-전달)를 지원한다. 파기 함수는 만료 JSON만 제거하고 재사용 방지용 식별 기록을 남긴다. rollback은 원문 또는 식별 기록이 있으면 중단한다.
- [V27](../../core-api/src/main/resources/db/migration/V27__add_guardian_booking_retention_counts.sql)은 파기 실행 이력에 집계 항목을 추가한다. 마이그레이션 적용만으로 실제 삭제가 활성화되지는 않는다.
- [V28](../../core-api/src/main/resources/db/migration/V28__add_voice_report_drafts.sql)은 [진료 녹음 리포트 초안](voice-analysis-worker-contract.md)을 지원한다. 확정 리포트 표는 바꾸지 않는다. [롤백](../../core-api/db/rollback/V28__remove_voice_report_drafts.sql)은 파기되지 않은 초안이 있으면 중단한다. 개발 DB의 [12월 12일 V28 적용 기록](https://github.com/bodeul110/bodeul-platform/actions/runs/48965815633)과 버킷·작업기 연결 검증은 구분한다.
- [V29](../../core-api/src/main/resources/db/migration/V29__add_companion_final_checks.sql)는 [환자 최종 확인](../design/patient-final-check.md)을 위한 별도 표를 추가한다. [롤백](../../core-api/db/rollback/V29__remove_companion_final_checks.sql)은 보존할 기록이 남으면 중단한다.
- [V30](../../core-api/src/main/resources/db/migration/V30__add_hospital_appointment_time.sql)은 [두 시각 계약](appointment-core-api.md#예약-시각)을 지원한다. [롤백](../../core-api/db/rollback/V30__remove_hospital_appointment_time.sql)은 저장된 병원 시각이 하나라도 있으면 중단한다.
- [V31](../../core-api/src/main/resources/db/migration/V31__add_follow_up_review_stars.sql)은 [별점](../design/booking-review-stars.md)을 기존 종합 평가와 별도 열에 보관한다. [롤백](../../core-api/db/rollback/V31__remove_follow_up_review_stars.sql)은 별점이 하나라도 남아 있으면 중단한다.
- [V32](../../core-api/src/main/resources/db/migration/V32__enable_manager_direct_matching.sql)는 기존 이력을 `ADMIN`으로 유지하며 본인 수락만 `MANAGER`로 기록한다. [롤백](../../core-api/db/rollback/V32__remove_manager_direct_matching.sql)은 직접 매칭 이력이 있으면 중단한다. 이 경우 기능부터 끄고 이력을 보존한다.
- [production 사전 점검](../operations/production-database-migration-readiness.md)은 연결·V14/V15 영향도에 한정된 검사다. 성공만으로 V16~V23 적용·호환성을 보장하지 않는다.
- [bootstrap](../../core-api/db/bootstrap/), Realtime RLS와 [검증 SQL](../../core-api/db/verification/)도 함께 확인한다. Flyway 버전만 맞추고 환경별 인증·권한 설정을 생략하지 않는다.
- 적용은 [Core API 런북](../operations/core-api-infrastructure-runbook.md)의 수동 workflow 경계를 따른다. 전체 DB reset이나 다른 환경에 대한 일괄 push를 하지 않는다.

## V28 → V31 격리 검증

2026-12-21 PostgreSQL 17.12의 일회용 로컬 DB에 `migrateDatabase`로 V28까지 적용하고 합성 예약 5건·종합 후기 및 정산 1건·무통장 원장 5건·결제 이벤트 5건을 준비했다. 원격 데이터나 운영 백업을 사용하지 않았다.

- V31까지 올린 뒤 기존 열의 값이 16행 모두 일치했다. 병원 시각과 세 항목 별점은 비어 있었다. 관리자 DB 역할에 최종 확인 표 조회 권한이 없었다. 친절도 열의 수정 권한은 Core 역할에 있고 관리자 역할에는 없었다.
- 새 입력이 없는 DB에서 V31 → V30 → V29 순으로 롤백 SQL을 실행했다. 새 객체는 사라지고 기존 16행은 그대로였지만 **Flyway 성공 이력은 V31로 남았다.** DDL만 되돌린 DB를 V28이라고 판단하거나 이력을 임의로 지우지 않는다. 사전에 따로 복제한 V28 DB에서 V31 재적용과 같은 비교를 통과했다.
- 별도 복제본에 별점·병원 예약 시각과 진행 중인 파기 모의 실행을 넣었다. 세 롤백이 각각 중단됐고 해당 값이 남았다. 실제 파기는 실행하지 않았다.

원격 적용 전에는 대상과 실제 이전 버전, 적용할 변경 전체, 쓰기 중단·복원 범위와 백업을 별도로 확인한다. [기존 배정과 입금 확인의 경합](../design/appointment-assignment-race.md)과 앱·서버의 정상 거래 검증도 구분한다.

## 복구와 소유권

[rollback SQL](../../core-api/db/rollback/)은 명시된 사전 조건을 만족할 때만 사용한다. 모든 migration의 무손실 자동 역전이 가능한 것은 아니다. production 변경 전에 복원 가능한 백업, 쓰기 중단 범위와 호환 가능한 앱 버전을 확보한다. V18 이후 종료 데이터나 V22 결제 이벤트가 있는 경우의 fail-closed 조건은 각 SQL과 도메인 계약을 우선한다.

이 목록은 버전을 중복 정의하려는 문서가 아니라 기존의 V15 중심 설명에서 현행 계약으로 이동하기 위한 색인이다. 실제 적용·삭제·복구는 이번 문서 갱신 범위에 포함하지 않는다.
