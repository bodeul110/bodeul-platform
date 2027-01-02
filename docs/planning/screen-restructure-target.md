# 완성본 기능 목표와 현재 앱

**최신 변경:** [채팅 나가기·약국 직접 입력·카드·예약 취소·정산·가입 서류·배지·한글 인식](../reports/2027-01-03-figma-final-interactions.md). 이 8개 항목은 아래 표보다 [새 동작과 조건](../design/figma-final-interactions.md)을 우선한다. V47~V49와 웹·서버 변경은 격리 환경 검증이며 현재 개발 서버에 배포됐다는 뜻이 아니다.

[가입·매칭·접수·프로필 후속 구현과 S24 검사](../reports/2027-01-02-figma-flow-validation.md)는 아래 비교표 이후 변경분이다. 앱에 반영한 기능과 신규 DB·Preview 배포 후 확인할 항목을 구분한다.

기준: [보들 어플 완성본 · Page 1](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=0-1), 플랫폼 `dev@99381d68`과 [후속 Android 변경](../reports/2027-01-02-figma-device-followups.md). 대표 화면과 실제 동작을 대조했다. 아래의 개발 검증은 운영 배포나 모든 시안의 픽셀 일치를 뜻하지 않는다.

**구현할 기능과 사용자가 밟는 순서는 완성본을 따른다.** 화면에 없는 동의·인가·금전 처리 규칙은 [기획·디자인·구현 기준](source-of-truth.md)을 따른다. 시안에 보이는 개인정보, 금액, 일정은 운영 데이터나 정책의 증거가 아니다.

홈과 권한은 [역할별 화면 대조](../design/figma-final-home-permissions.md), 공통 리소스는 [완성본 스타일과 Android 대응표](../design/figma-final-token-map.md)에서 확인한다.

## 기능별 대조

| 기능 | 완성본에서 확인한 동작 | 현재 구현과 남은 차이 |
| --- | --- | --- |
| 시작·로그인 | [시작](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-12337)에서 빠른 시작·이메일 로그인으로 이동하고 회원가입은 [유형 선택](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-14318)으로 이어진다. | [유형 선택 화면·시트](../design/figma-member-entry.md)에서 기존 인증과 가입을 연결한다. [휴대폰 번호 확인과 단계별 가입](../design/figma-phone-signup.md)은 로컬 검증 빌드에만 연결했다. 실제 문자 발송·실명 확인·Apple 연동은 제외한다. |
| 환자·보호자 홈 | [홈](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-6666)의 하단 메뉴는 홈·캘린더·이용내역·채팅·마이로 나뉜다. | [Android 메뉴](../../app/src/main/res/menu/menu_client_bottom_navigation.xml)도 5개다. 이전 공통 4탭 설명으로 되돌리지 않는다. |
| 예약 일정 | [만남 시간](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-1692)과 [병원 예약 시간](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-1959)을 별도로 입력한다. 병원 예약 시간이 만남 시간보다 이르면 오류를 표시한다. | [두 시각 선택·복원](../design/booking-two-times.md)과 승인·생성·수정·조회 계약을 구현했다. 종전 예약에 시간을 추정해 넣지 않는다. [개발 DB V30과 환자 앱](../reports/2026-12-21-dev-v31-device.md)에서 두 시각의 생성·수정·복원을 확인했다. |
| 매니저 매칭 | [매칭 목록](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-8430) → [매칭 상세의 매칭하기](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-9594). [완료](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-21591)와 [실패](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-21639) 화면이 있다. | [직접 매칭](../design/manager-direct-matching.md)과 관리자 배정 모두 [개발 DB V32·실기기](../reports/2026-12-22-dev-v32-device.md)에서 환자의 리포트 조회까지 확인했다. 배정 전에는 병원·일정만 공개한다. 지도는 실제 병원명으로 별도 검증했다. 매칭 후 모의 결제는 아래의 개발 전용 흐름이다. |
| 예약 완료·결제 | [카드](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-7289)는 매칭 후 자동 결제, [무통장입금](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-7467)은 매칭 후 입금 안내로 갈린다. | [신청 완료 구현 기록](../design/figma-final-booking-completion-2026-11-13.md)과 [결제 이슈](https://github.com/bodeul110/bodeul-platform/issues/27)를 구분한다. 신청 완료는 승인·입금 완료가 아니다. [개발용 모의 결제](../design/after-match-payment-preview.md)는 매니저가 수락할 때 카드 모의 처리 또는 최대 3시간 입금 대기로 나뉜다. |
| 동행 진행 | [동행 진행 1](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-10211)부터 [동행 진행 9](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-10821)까지 9개 그룹이고 [모든 단계 완료](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-10883) 뒤 환자 최종 확인을 안내한다. | [타임라인 매핑](../../app/src/main/java/com/example/bodeul/ui/manager/ManagerGuideTimelinePolicy.java)은 여러 서버 단계를 한 그룹에 표시할 수 있다. 화면 번호는 저장 순번이 아니다. 신규·복원과 기존 7단계 세션의 표시 검증은 [#422](https://github.com/bodeul110/bodeul-platform/issues/422)에서 구분한다. |
| 병원 입성 | [동행 진행 2](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-10309) → [구간 선택](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-11123) → 재생·일시정지 또는 도착 확인. | [개발용 영상 두 구간](../design/hospital-route-video.md)을 실제 파일로 재생한다. 운영에서는 승인 자산 전달 전까지 글·지도를 유지한다. 영상 재생·종료는 동행 단계를 바꾸지 않는다. |
| 환자 최종 확인 | [입력 전](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-11282)·[입력 후](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-11394)에 컨디션, 소지품, 귀가 알림, 보호자 전달사항, 서비스 종료가 있다. | [환자 최종 확인](../design/patient-final-check.md)을 복귀 단계에 연결했다. 기존 300자 일지와 500자 전달사항은 별도다. [개발 DB V29와 실기기](../reports/2026-12-21-dev-v31-device.md)에서 초안 복원·종료·리포트 전달을 확인했다. 기기 간 알림 수신은 별도다. |
| 최종 리포트 | [환자 화면](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-19303)의 PDF 리포트 저장·가족에게 공유와 [공유창](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-16440). | [조회 화면](../../app/src/main/java/com/example/bodeul/ui/report/FinalReportActivity.java)에 [본인 PDF 저장·공유](../design/final-report-pdf.md)를 추가했다. [개발 실기기](../reports/2026-12-22-final-report-export.md)에서 저장 파일과 공유창을 확인했다. 보호자 동의는 조회 전용이며 종료 후 매니저에게 가려진 내용은 내보내지 않는다. |
| 후기 | [별점 남기기](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-18646)는 친절도·전문성·소통 만족도를 각각 평가한다. | [항목별 별점](../design/booking-review-stars.md)을 완료 상세·이용 내역에서 입력하고 다시 읽는다. 기존 종합 평가는 변환하지 않는다. [개발 DB V31과 실기기](../reports/2026-12-21-dev-v31-device.md)에서 세 점수 저장과 앱 재실행 후 조회를 확인했다. |

## 추가로 연결한 흐름

| 진입 | 가능한 동작 | 구분할 점 |
| --- | --- | --- |
| [비밀번호 찾기](../design/figma-password-recovery.md) | 개발용 이메일 인증번호 확인 후 비밀번호 재설정 | 휴대폰 가입·실명 인증과 다르다. |
| [사전 질문](../design/booking-care-preview.md) | 환자 본인이 등록·수정하고 담당 매니저가 조회한다. 문진 준비·진료 화면에서 입력 방식을 바꿔도 질문을 확인한다. | 추가 정보 검수 옵션을 켠 개발 빌드의 가상 예약만 사용한다. 질문은 리포트에 자동으로 복사되지 않는다. |
| [매니저 상세·동행온도](../design/manager-profile-and-match-filters.md) | 배정 후 공개 프로필, 본인 소개, 성별·나이·지역·날짜·만남시간 필터 | [개발 검증](https://github.com/bodeul110/bodeul-platform/pull/621#issuecomment-8284399027). 승인 전 자격이나 서류 원본을 공개하지 않는다. |
| [예약 알림](../design/figma-notification-inbox.md)·[채팅](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-15194) | 알림에서 해당 배정 열기, 채팅에서 이용 상세 왕복, 환자·보호자의 매니저 프로필 열기 | 알림함 조회와 기기 푸시 수신은 별개다. 재배정·취소·동의 변경 시 조회 권한을 다시 확인한다. |

## 여섯 기능의 개발 검증

완성본과 다른 여섯 기능의 체크리스트는 [#555](https://github.com/bodeul110/bodeul-platform/issues/555)에서 관리한다. 여섯 기능 모두 개발 환경에서 확인했다. 운영 반영과는 구분한다.

1. **동행 종료:** 9개 표시 그룹과 서버 7·13단계 이력을 구분한다. [첫 진입·메모 복원](../reports/2026-12-06-manager-guide-first-entry.md)과 [최종 확인·일지·리포트](../reports/2026-12-21-dev-v31-device.md)는 개발 실기기에서 확인했다.
2. **예약·매칭:** [두 경로의 실기기 결과](../reports/2026-12-22-dev-v32-device.md)에서 변경된 일정으로 직접 매칭하고 별도 예약은 관리자가 배정했다. 두 건 모두 매칭 내역에서 시작해 종료·리포트 조회까지 이어졌다.
3. **후기·최종 리포트:** [항목별 별점](../reports/2026-12-21-dev-v31-device.md)과 [본인 리포트 파일 생성·공유](../reports/2026-12-22-final-report-export.md)를 개발 환경에서 확인했다. 공유창을 열었다고 실제 가족에게 전달됐다고 판단하지 않는다.
4. **매칭 후 결제:** [개발 DB V33과 S24](../reports/2026-12-22-after-match-payment-preview.md#개발-preview-실기기-검증)에서 카드는 매니저 수락과 동시에, 무통장은 환자의 모의 입금 확인 후에만 배정됐다. 재전송해도 예약별 동행은 한 건이었다. 실제 카드 승인·계좌 수취·환불·정산은 열지 않는다.

기존 [보호자 예약·조회 검증 #419](https://github.com/bodeul110/bodeul-platform/issues/419)는 개발에서 완료됐다. 동의 철회 후 같은 리포트는 보호자에게 403, 환자 본인에게 200이었다. 이는 운영 활성화나 별도 자료 공유 허가가 아니다. 다른 화면의 11월 반영 내역은 [디자인 색인](../design/README.md)을 본다.
