# 매칭 후 모의 결제 검증

2026-12-22 · [피그마 완성본과의 차이 #555](https://github.com/bodeul110/bodeul-platform/issues/555) · [설계와 개발 옵션](../design/after-match-payment-preview.md)

## 에뮬레이터와 격리 DB 검증

개발 브랜치 `4551d8dc`를 바탕으로 작업한 변경분을 검사했다. Android 14 에뮬레이터에서는 합성 예약과 테스트 저장소를 사용했다. 서버는 테스트용 인증 주체와 일회용 PostgreSQL 17.12에서 확인했다. 이 단계에서는 공유 DB나 운영 API, 결제 사업자에 연결하지 않았다.

| 구간 | 결과 |
| --- | --- |
| 환자 신청 | 카드·무통장 모두 신청만 완료한다. 만남·진료 시각을 별도로 표시하고 견적을 사용한다. 재전송은 같은 신청 ID와 같은 경로를 사용하며 기존 결제 경로로 우회하지 않는다. |
| 카드 수락 | 매니저 2명이 같은 예약을 수락하려 해도 1명만 배정된다. 응답 유실 후 같은 요청의 재시도는 세션을 복제하지 않는다. 매칭 기한이 지나면 수락·수정·재접수로 되살릴 수 없다. |
| 무통장 수락 | 3시간 이내인 서버 기한과 금액을 표시한다. 대기 중 세션·배정 이력은 0건이고 매니저의 환자 상세 접근을 거절한다. 취소·만료 후 다른 매칭이 가능해진다. |
| 모의 입금 | 본인 외 계정, 변경된 금액·버전, 비활성 매니저, 심사 취소, App Check 누락을 거절한다. 대화상자 취소는 요청을 보내지 않는다. 만료 응답을 받으면 열려 있는 확인창이 닫힌다. |
| 배정 후 | 카드와 입금 각각 세션 1건, 배정 감사 1건이다. 입금 원장·결제 이벤트 0건, 승인 번호·승인 시각·제공자 없음. 일반 관리자 배정으로 모의 결제 전 단계를 생략할 수 없다. |

### 로컬 검사 기록

- Android: `assembleDebug testDebugUnitTest`를 기본 설정과 `-PbodeulMatchPaymentPreviewEnabled=true` 각각 실행해 601건씩 통과했다. 생성된 플래그가 각각 꺼짐·켜짐인 것을 대조했다. `assembleDebugAndroidTest`와 `:app:verifyReleaseAppCheckClasspath`도 통과했다.
- 화면: 375×812dp, 글자 100%에서 신청·상세·예약 이력·매니저 매칭·보호자 예약 등 7개 묶음 81건 통과. 확인창에 공통 고대비 버튼 스타일을 적용한 뒤 핵심 5건을 기본 화면과 360×640dp, 글자 200%에서 각각 재검사해 통과했다. [신청 완료](../../app/src/androidTestDebug/java/com/example/bodeul/debug/BookingCompletionFigmaTest.java) · [예약 상세](../../app/src/androidTestDebug/java/com/example/bodeul/debug/BookingStatusFigmaTest.java) · [매니저 직접 매칭](../../app/src/androidTestDebug/java/com/example/bodeul/debug/ManagerDirectMatchTest.java).
- Core API: `.\core-api\gradlew.bat -p core-api check --console=plain` 704건 통과. [인증과 입력 검사](../../core-api/src/test/java/com/bodeul/core/appointment/PreviewPaymentApiIntegrationTests.java)에서 기본 비활성화와 운영 프로필 혼합 차단도 확인했다.
- 격리 DB: V1부터 V33까지 적용하고 모의 예약이 없는 상태에서 V33을 되돌려 V32 함수 보존을 확인한 뒤 재적용했다. `guardianBookingApprovalPostgresTest` 94건 통과. [신청부터 재조회까지의 검사](../../core-api/src/test/java/com/bodeul/core/appointment/GuardianBookingTransactionPostgresTests.java)에는 실제 컨트롤러·저장소를 사용한 MockMvc JSON 왕복과 모의 예약이 남은 경우의 롤백 거부가 포함된다.
- 검증 한계: `lintDebug`는 기존 최소 API 호환 오류 25건으로 실패했다(경고 615건). 이전 검사와 비교해 추가 진단은 없었다. 릴리스 설정 생성은 서명 검증 단계에서 중단했으며 서명 정책을 변경하거나 릴리스를 빌드하지 않았다.

## 개발 Preview 실기기 검증

[플랫폼 #583](https://github.com/bodeul110/bodeul-platform/pull/583)의 `dev@b8a9fabb`로 [개발 DB V33](https://github.com/bodeul110/bodeul-platform/actions/runs/51020782505)을 적용한 뒤 [Core API Preview](https://github.com/bodeul110/bodeul-platform/actions/runs/51021594915)를 배포했다. Galaxy S24에서 [개발 옵션](../design/after-match-payment-preview.md#개발에서-켜는-조건)을 켠 앱으로 환자와 전용 매니저 계정을 번갈아 사용했다. 두 계정 모두 App Check를 포함한 개발 서버 인증을 거쳤다.

| 시점 | 카드 | 무통장입금 |
| --- | --- | --- |
| 환자 신청 | 동의 후 신청. 40,000원, 48시간 매칭 대기 | 동의 후 신청. 40,000원, 48시간 매칭 대기 |
| 매니저 수락 | 모의 카드 결제와 배정 동시에 완료 | 3시간 입금 대기. 세션·배정 이력 0건, 매니저 상세 조회 403 |
| 환자 확인 | 별도 확인 없이 완료 상태 유지 | 한국 시각 기한과 금액 표시. 돌아가면 상태·버전 유지, 모의 입금 확인 시 배정 완료 |
| 같은 요청 재전송 | 최초 수락 요청에 같은 세션 ID 반환 | 최초 입금 확인을 다시 보내도 같은 배정 유지 |

- 예약 입력값은 합성 데이터로 채우고 실제 앱의 신청·수락·입금 확인 버튼을 사용했다. 완료 화면에서 만남 시각과 병원 예약 시각을 따로 확인했다. 수락 전에는 두 건 모두 매니저 상세 조회가 거절됐다(403).
- 계정 전환과 재실행 후 환자의 예약 상세와 매니저의 매칭 내역을 다시 열었다. 양쪽에서 조회한 예약·담당자·세션 ID가 개발 DB와 일치했다. 재전송 후에도 예약별 13단계 세션과 직접 배정 이력은 각각 1건이었다.
- 두 예약은 환자 앱에서 취소했다. 예약과 동행이 모두 취소됐고 재진입 시 **예약 취소 · 실제 결제 없음**이 표시됐다. 두 건의 실제 결제 이벤트·입금 원장은 0건이며 승인 번호·승인 시각·결제 제공자 값도 없었다. 검증 전부터 있던 예약 31건, 동행 19건, 배정 이력 17건, 결제 이벤트 18건, 입금 원장 4건, 병원 가이드 2건은 내용이 바뀌지 않았다.
- 전용 매니저의 심사 승인을 해제하고 로그인을 차단했다. 실제 수취·환불·정산 및 [운영 입금 준비 #27](https://github.com/bodeul110/bodeul-platform/issues/27)은 이 검증에 포함하지 않는다.
