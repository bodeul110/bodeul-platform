# 매칭 후 모의 결제 검증

2026-12-22 · [피그마 완성본과의 차이 #555](https://github.com/bodeul110/bodeul-platform/issues/555) · [설계와 개발 옵션](../design/after-match-payment-preview.md)

## 검증 범위

기준은 플랫폼 `dev@4551d8dc`다. Android 14 에뮬레이터에서는 합성 예약과 테스트 저장소를 사용했다. 서버는 테스트용 인증 주체와 일회용 PostgreSQL 17.12에서 확인했다. 공유 Preview에 연결한 실기기 시험과 구분한다. 결제 검증 과정에서 운영 API, 실제 계좌, 결제 사업자, 공유 DB에는 요청하지 않았다.

| 구간 | 결과 |
| --- | --- |
| 환자 신청 | 카드·무통장 모두 신청만 완료한다. 만남·진료 시각을 별도로 표시하고 견적을 사용한다. 재전송은 같은 신청 ID와 같은 경로를 사용하며 기존 결제 경로로 우회하지 않는다. |
| 카드 수락 | 매니저 2명이 같은 예약을 수락하려 해도 1명만 배정된다. 응답 유실 후 같은 요청의 재시도는 세션을 복제하지 않는다. 매칭 기한이 지나면 수락·수정·재접수로 되살릴 수 없다. |
| 무통장 수락 | 3시간 이내인 서버 기한과 금액을 표시한다. 대기 중 세션·배정 이력은 0건이고 매니저의 환자 상세 접근을 거절한다. 취소·만료 후 다른 매칭이 가능해진다. |
| 모의 입금 | 본인 외 계정, 변경된 금액·버전, 비활성 매니저, 심사 취소, App Check 누락을 거절한다. 대화상자 취소는 요청을 보내지 않는다. 만료 응답을 받으면 열려 있는 확인창이 닫힌다. |
| 배정 후 | 카드와 입금 각각 세션 1건, 배정 감사 1건이다. 입금 원장·결제 이벤트 0건, 승인 번호·승인 시각·제공자 없음. 일반 관리자 배정으로 모의 결제 전 단계를 생략할 수 없다. |

## 검사 기록

- Android: `assembleDebug testDebugUnitTest`를 기본 설정과 `-PbodeulMatchPaymentPreviewEnabled=true` 각각 실행해 601건씩 통과했다. 생성된 플래그가 각각 꺼짐·켜짐인 것을 대조했다. `assembleDebugAndroidTest`와 `:app:verifyReleaseAppCheckClasspath`도 통과했다.
- 화면: 375×812dp, 글자 100%에서 신청·상세·예약 이력·매니저 매칭·보호자 예약 등 7개 묶음 81건 통과. 확인창에 공통 고대비 버튼 스타일을 적용한 뒤 핵심 5건을 기본 화면과 360×640dp, 글자 200%에서 각각 재검사해 통과했다. [신청 완료](../../app/src/androidTestDebug/java/com/example/bodeul/debug/BookingCompletionFigmaTest.java) · [예약 상세](../../app/src/androidTestDebug/java/com/example/bodeul/debug/BookingStatusFigmaTest.java) · [매니저 직접 매칭](../../app/src/androidTestDebug/java/com/example/bodeul/debug/ManagerDirectMatchTest.java).
- Core API: `.\core-api\gradlew.bat -p core-api check --console=plain` 704건 통과. [인증과 입력 검사](../../core-api/src/test/java/com/bodeul/core/appointment/PreviewPaymentApiIntegrationTests.java)에서 기본 비활성화와 운영 프로필 혼합 차단도 확인했다.
- 격리 DB: V1부터 V33까지 적용하고 모의 예약이 없는 상태에서 V33을 되돌려 V32 함수 보존을 확인한 뒤 재적용했다. `guardianBookingApprovalPostgresTest` 94건 통과. [신청부터 재조회까지의 검사](../../core-api/src/test/java/com/bodeul/core/appointment/GuardianBookingTransactionPostgresTests.java)에는 실제 컨트롤러·저장소를 사용한 MockMvc JSON 왕복과 모의 예약이 남은 경우의 롤백 거부가 포함된다.
- 검증 한계: `lintDebug`는 기존 최소 API 호환 오류 25건으로 실패했다(경고 615건). 이전 검사와 비교해 추가 진단은 없었다. 릴리스 설정 생성은 서명 검증 단계에서 중단했으며 서명 정책을 변경하거나 릴리스를 빌드하지 않았다.

## 공유 개발 환경에서 남은 확인

1. [활성화 순서](../design/after-match-payment-preview.md#개발에서-켜는-조건)에 따라 개발 DB·서버·앱을 준비한다. 승인된 개발 매니저와 다른 계정의 개발 환자를 사용한다. 유효한 가이드가 있는 병원·진료과, 매니저 성별 무관, 겹치지 않는 미래 일정을 고른다.
2. 카드와 무통장으로 각각 신청해 매니저 직접 수락 전후의 화면을 비교한다. 무통장은 실제 돈을 보내지 않고 환자 본인의 모의 확인만 사용한다. 재진입 후 매니저의 내 동행과 환자의 예약 상세가 같은 배정을 가리키는지 확인한다.
3. 실제 수취·환불·정산과 [입금 운영 준비 #27](https://github.com/bodeul110/bodeul-platform/issues/27)는 별도다. 이 시험으로 운영 전환을 승인하지 않는다.
