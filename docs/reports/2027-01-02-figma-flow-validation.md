# 피그마 완성본 후속 구현과 검증

기준: [완성본 Page 1](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=0-1), `dev@c1a91478` 이후 로컬 변경. [#625](https://github.com/bodeul110/bodeul-platform/pull/625)의 매니저 배정 취소·재배정은 기존 기능이다. 이 기록은 이전 화면 점검 이후의 차이만 다룬다.

## 변경과 범위

| 영역 | 확인할 동작 | 제한 |
| --- | --- | --- |
| [회원 연결](../design/preview-member-enrollment.md) | 승인된 개발 앱에서 최초 역할 누락 시 본인 프로필만 연결한 뒤 한 번 재시도 | V39와 Preview 필요. 미인증 이메일·관리자 제외. 연락처는 전화번호 단독 매칭에서 제외 |
| [예약](../design/booking-match-eligibility.md) | 직접 매칭할 수 없는 성별 조건과 병원·진료과 가이드 누락을 접수 전 거절. 휠체어·와상은 문의 안내 | 기존 관리자 배정·예약 조회·기존 결제 유지 |
| [접수·진료](../design/guide-ticket-and-answers.md) | 스캔 결과 확인, 재시도·직접 입력, 질문별 답변을 진료 메모로 저장·복원 | 번호와 대기시간만 인식한다. 병원별 실제 인쇄물 테스트와 OCR은 별도 |
| [프로필](../design/profile-portrait-preview.md)·[문의](../design/figma-final-support-implementation-2026-11-16.md) | 본인 사진 선택·복원, 문의 사진 한 장 선택·삭제·동의·조회 | 통합 개발 앱의 가상 자료용. 관리자 웹은 사진 표시 미지원. 실제 서류 전송 금지 |
| [채팅](../design/chat-unread-tab.md)·[알림](../design/foreground-appointment-alerts.md) | 열람 가능한 방만 미리보기·안 읽은 수. 홈에서 매칭·동행 시간 채널별 알림 | 새 서버가 필요하다. 기존 서버는 읽음 표시로 대체. 홈 조회는 백그라운드 발송이 아니다 |
| [계정](../design/google-account-link-preview.md)·[길안내](../design/hospital-route-video.md) | 본인 비밀번호 재확인 후 동일 메일 Google 계정 연결·해제. 동일 단계·영상 중단 위치 보존 | 다른 회원 병합·삭제나 선택 동의는 하지 않는다. 영상은 승인한 내장 두 편만 지원 |

## 재현

- 일반 앱: `gradlew.bat assembleDebug testDebugUnitTest :app:verifyReleaseAppCheckClasspath lintDebug`
- 통합 앱: `gradlew.bat -PbodeulIntegratedPreview=true -PbodeulCareDetailsPreview=true assembleDebug assembleDebugAndroidTest :app:verifyIntegratedAppCheckClasspath testDebugUnitTest lintDebug`. 검수 영상과 개발 설정은 Git에 넣지 않는다.
- Core API: `core-api\gradlew.bat -p core-api check guardianBookingApprovalPostgresTest`에 로컬 PostgreSQL 17 격리 DB 두 개(예약·이메일 복구)를 연결했다. V1~V39, [가입 권한 검사](../../core-api/db/verification/member_enrollment.sql), [가입 롤백](../../core-api/db/rollback/V39__remove_new_member_enrollment.sql), V38 재매칭과 롤백을 확인했다.
- Android 단위 687건, Core API 810건(이메일 복구 5건 및 보호자 연락처 연결 회귀 2건 포함), PostgreSQL 106건 통과. 통합 lint 오류 0건·경고 10건. 기존 의존성 버전은 올리지 않았고 Google 코드 스캐너를 추가했다.

## 실기기와 외부 확인

Galaxy S24의 기기 테스트는 개발용 앱 위에서 가상 회원·예약과 합성 입력을 사용한다. 프로필·문의 사진은 축소 및 화면 동작 검사이지 실제 계정으로 서버에 사진을 올린 결과가 아니다. 매니저 증빙은 모의 저장소이며 실제 심사를 변경하지 않았다.

| S24 검사 묶음 | 통과 | 구분 |
| --- | ---: | --- |
| 예약·접수·질문 답변·진료·길안내 | 42 | 합성 스캔 결과, 내장 영상 두 편과 화면 회전·복귀 |
| 계정·알림 설정과 디버그 인증 공급자 제외 | 35 | Google 인증 창은 모의 응답, APK 클래스 확인 |
| 신규 회원 오류 구분·사진·상세 화면·프로필·직접 매칭·PDF | 66 | 역할 전환·조회 차단·취소·매칭 검사 포함 |
| 고객센터·보호자 예약·매니저 증빙 | 24 | 문의 14건, 보호자 예약 7건, 증빙 3건 |
| 기존 개발 매니저 보호 API | 1 | Play Integrity 신규 토큰과 실제 개발 서버의 예약 알림·채팅 활동 조회 성공 |

총 168개 항목은 여러 실행에서 중복을 제외한 결과다. 프로필의 본인 사진 조회를 테스트 저장소에 추가했고, 화면 복귀 직후 첫 탭이 누락된 경로는 입력 가능한 창이 안정된 뒤 한 번만 탭하도록 검사했다. 실패했던 고객센터 14건과 상세 화면 19건은 각각 해당 묶음을 전부 다시 통과했다. 신규 서버 기능은 기존 Preview 조회 성공과 구분한다.

[후속 구현과 검증 결과](2027-01-02-figma-companion-finish.md)에서 아래 항목의 실기기·격리 시험과 추가 확인 조건을 구분한다.

당시 남은 검증: 개발 DB·Preview 반영 후 새 계정의 가입부터 첫 예약, 실제 두 기기 위치·푸시, 실물 접수표, 계정 연결 후 재로그인, 실제 문의·사진 전송, 증빙 재심사, 신규 후기 반영, 무통장 재배정과 PDF 외부 앱 인계. 실명 확인·SMS·선택 약관·탈퇴·실결제·운영 영상 배포는 별도 계약과 정책이 필요하다. 맥미니는 이번 범위에 포함하지 않았다.
