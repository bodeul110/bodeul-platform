# 완성본 기능 목표와 현재 앱

기준: 2026-12-09, [보들 어플 완성본 · Page 1](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=0-1), 플랫폼 `dev@a7eb98c2`. 아래 표는 대표 화면의 실제 문구·버튼과 현재 코드를 대조한 결과다. 전체 프로토타입, 실기기 또는 운영에 대한 합격표가 아니다.

**구현할 기능과 사용자가 밟는 순서는 완성본을 따른다.** 화면에 없는 동의·인가·금전 처리 규칙은 [기획·디자인·구현 기준](source-of-truth.md)을 따른다. 시안에 보이는 개인정보, 금액, 일정은 운영 데이터나 정책의 증거가 아니다.

## 기능별 대조

| 기능 | 완성본에서 확인한 동작 | 현재 구현과 남은 차이 |
| --- | --- | --- |
| 환자·보호자 홈 | [홈](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-6666)의 하단 메뉴는 홈·캘린더·이용내역·채팅·마이로 나뉜다. | [Android 메뉴](../../app/src/main/res/menu/menu_client_bottom_navigation.xml)도 5개다. 이전 공통 4탭 설명으로 되돌리지 않는다. |
| 예약 일정 | [만남 시간](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-1692)과 [병원 예약 시간](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-1959)을 별도로 입력한다. 병원 예약 시간이 만남 시간보다 이르면 오류를 표시한다. | [예약 생성·수정 요청](../../core-api/src/main/java/com/bodeul/core/appointment/AppointmentController.java)은 `appointmentAt` 한 값만 받는다. 둘을 독립 저장·복원하고, 한 값만 있는 기존 예약에 다른 시각을 지어내지 않아야 한다. |
| 매니저 매칭 | [매칭 목록](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-8430) → [매칭 상세의 매칭하기](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-9594). [완료](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-21591)와 [실패](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-21639) 화면이 있다. | [매니저 앱](../../app/src/main/java/com/example/bodeul/ui/manager/ManagerMatchingOverview.java)은 이미 배정된 건을 보여주고 관리자 웹에서 배정한다. 매니저가 직접 매칭하는 API는 별도 구현 대상이다. 공개할 필드, 중복 배정 방지, 관리자 배정과의 경합을 먼저 정한다. 선착순이나 AI 알고리즘을 시안에서 추정하지 않는다. |
| 예약 완료·결제 | [카드](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-7289)는 매칭 후 자동 결제, [무통장입금](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-7467)은 매칭 후 입금 안내로 갈린다. | [신청 완료 구현 기록](../design/figma-final-booking-completion-2026-11-13.md)과 [결제 이슈](https://github.com/bodeul110/bodeul-platform/issues/27)를 구분한다. 신청 완료는 승인·입금 완료가 아니다. 두 갈래 모두 제품 목표이며, 실제 수취·환불·카드 승인은 별도 검증이 필요하다. |
| 동행 진행 | [동행 진행 1](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-10211)부터 [동행 진행 9](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-10821)까지 9개 그룹이고 [모든 단계 완료](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-10883) 뒤 환자 최종 확인을 안내한다. | [타임라인 매핑](../../app/src/main/java/com/example/bodeul/ui/manager/ManagerGuideTimelinePolicy.java)은 여러 서버 단계를 한 그룹에 표시할 수 있다. 화면 번호는 저장 순번이 아니다. 신규·복원과 기존 7단계 세션의 표시 검증은 [#422](https://github.com/bodeul110/bodeul-platform/issues/422)에서 구분한다. |
| 환자 최종 확인 | [입력 전](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-11282)·[입력 후](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-11394)에 컨디션, 소지품, 귀가 알림, 보호자 전달사항, 서비스 종료가 있다. | [현재 종료 버튼](../../app/src/main/java/com/example/bodeul/ui/manager/ManagerGuideFinalBinder.java)은 기존 단계 입력·일지로 연결한다. 종료 전 메모와 300자 일지는 위 최종 확인을 대신하지 않는다([#423](https://github.com/bodeul110/bodeul-platform/issues/423)). 실제 알림은 수신 대상·동의·중복 전송을 검증해야 한다. |
| 최종 리포트 | [최종 리포트](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-11317)에 PDF 리포트 저장·공유가 있다. | [조회 화면](../../app/src/main/java/com/example/bodeul/ui/report/FinalReportActivity.java)과 [구현 기록](../design/figma-final-report-2026-11-15.md)은 역할별 읽기까지다. 파일 생성·외부 공유는 별개이며 종료 후 매니저에게 가려진 내용은 다시 노출하지 않는다. |
| 후기 | [별점 남기기](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-18646)는 친절도·전문성·소통 만족도를 각각 평가한다. | [현재 평가 모델](../../app/src/main/java/com/example/bodeul/domain/model/AppointmentFollowUpReviewRating.java)은 종합 평가 한 개다. 기존 후기를 세 항목으로 복제하지 않고 항목별 입력·저장·재조회가 일치해야 한다. |

## 다음 구현 순서

완성본과 다른 여섯 기능의 체크리스트는 [#555](https://github.com/bodeul110/bodeul-platform/issues/555)에서 관리한다. 아래 순서는 구현 제안이며 완료·배포를 뜻하지 않는다.

1. **동행 종료:** 9개 표시 그룹과 서버 7·13단계 이력을 구분한 채 최종 확인 입력을 연결한다. 저장 실패·재진입·중복 종료를 검사하고 환자·동의한 보호자의 리포트 조회를 유지한다. [12월 6일 개발 검증](../reports/2026-12-06-manager-guide-first-entry.md)은 첫 진입·메모 복원·환자 리포트까지의 근거이지, 최종 확인 전체 통과가 아니다.
2. **예약·매칭:** 두 시각을 생성·수정·상세에서 왕복 검증한 뒤 매니저 직접 매칭을 연결한다. 관리자 배정을 유지하고 한 예약의 동시 수락은 한 명만 성공해야 한다.
3. **종료 후 기능·결제:** 세 항목 후기, 인가된 리포트 PDF·공유, 매칭 후 수단별 결제를 각각 검증한다. 동의 없는 공유나 실제 청구를 시연용 버튼으로 대체하지 않는다.

기존 [보호자 예약·조회 검증 #419](https://github.com/bodeul110/bodeul-platform/issues/419)는 개발에서 완료됐다. 동의 철회 후 같은 리포트는 보호자에게 403, 환자 본인에게 200이었다. 이는 운영 활성화나 별도 자료 공유 허가가 아니다. 다른 화면의 11월 반영 내역은 [디자인 색인](../design/README.md)을 본다.
