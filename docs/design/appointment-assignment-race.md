# 관리자 배정과 입금 확인의 경합

[기능 대조](../planning/screen-restructure-target.md)의 매니저 직접 매칭과 [입금 운영 기준](../planning/policy-review-2026-12-21.md)을 연결하기 전에 기존 관리자 배정의 조건을 확인한다.

- 작업 목적: 동일한 예약을 두 요청이 잡아도 세션·담당자·배정 이력과 입금 원장이 서로 다른 상태로 남지 않도록 검증한다.
- 선택한 방식: 일회용 로컬 PostgreSQL에서 보호자 예약을 만들고, 환자의 입금자명 등록과 관리자 입금 확인을 거쳐 두 배정 요청을 같은 예약 버전으로 실행한다.
- 대안: 순차로 두 번 호출하거나 모의 저장소의 반환값만 비교할 수도 있다.
- 선택 이유: 실제 행 잠금 중 대기와 선행 트랜잭션의 확정·취소 차이는 순차 검사로 구분되지 않는다.
- 리스크: [기존 DB 함수](../../core-api/src/main/resources/db/migration/V22__add_bank_transfer_payment_contract.sql)는 무통장입금 확인 전에 배정을 막는다. 이 조건을 없애 매칭 후 결제 시안을 흉내 내면 결제되지 않은 예약이 확정된 동행으로 노출될 수 있다.

## 대상 경계

현재 검증 대상은 관리자 배정이다. [완성본의 매칭하기](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-9594)에 필요한 미배정 목록, 신청 권한이나 결제 대기 상태를 새로 열지 않는다. Core 역할에 관리자 함수를 허용하지 않는다.

직접 매칭과 연결할 때에는 미배정 상태에서 허용할 정보, 매니저 신청과 관리자 확정이 같은 예약을 선점하는 규칙, 결제 대기 만료·취소 시 배정을 돌려놓는 시점을 구분해야 한다. 기존 예약에 새 결제 순서를 소급하지 않는다.

## 확인하는 경우

| 상황 | 기대 결과 |
| --- | --- |
| 무통장입금 확인 전 | 배정 거부(`P0001`). 입금자명 등록과 관리자 입금 확인은 구분한다. |
| 입금 확인 후 이전 예약 버전으로 요청 | 변경 충돌(`40001`). 최신 버전을 읽어야 한다. |
| 사용자 서버 역할에서 관리자 배정 호출 | 실행 권한 없음(`42501`). |
| 첫 트랜잭션이 확정됨 | 대기하던 요청은 예약 상태 충돌(`P0001`). 첫 매니저와 세션이 남는다. |
| 첫 트랜잭션이 취소됨 | 대기하던 두 번째 매니저에게 배정된다. 첫 세션과 감사 기록은 남지 않는다. |
| 매칭 뒤 입금 확인을 다시 보냄 | 같은 작업 번호와 본문은 중복 처리하지 않는다. 같은 번호로 금액을 바꾸면 충돌(`P0003`). |

두 경합 모두 세션·담당자·배정 이력은 한 건씩 일치해야 한다. 원장의 금액·처리자·버전, 생성·입금자명 변경·입금 확인 이벤트 각 한 건, 관리자 감사의 작업 번호·처리자·결과·사유·시각을 확인한다. [관리자 웹](https://github.com/bodeul110/bodeul-admin-web/blob/dev/server/admin-companion-assignments.ts)은 예약 상태와 버전 충돌을 각각 다른 사유의 409로 반환한다.

[격리 검증 스크립트](../../core-api/db/verification/verify_guardian_booking_approval_migration.sh)의 `guardianBookingApprovalPostgresTest`에서 [경합 검사](../../core-api/src/test/java/com/bodeul/core/appointment/GuardianBookingTransactionPostgresTests.java)와 [입금·배정 검증 자료](../../core-api/src/test/java/com/bodeul/core/appointment/GuardianBookingAssignmentFixture.java)를 사용한다. 합성 예약에 대한 DB 역할 검사다. 실계좌, 운영자 로그인, 실제 입금·환불 또는 매니저 직접 수락의 증적은 아니다.

2026-12-21 로컬 PostgreSQL 17.12에서 V31까지 적용한 일회용 DB로 위 두 경합을 포함한 예약 검사 65건, 연계 검사 3건을 통과했다. 실제 개발·운영 DB에는 적용하지 않았다.
