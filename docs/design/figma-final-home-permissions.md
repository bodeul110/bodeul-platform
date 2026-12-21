# 완성본의 역할별 홈과 권한 안내

2026-12-21, [보들 어플 완성본 · Page 1](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=0-1)과 Android 기준. [#304](https://github.com/bodeul110/bodeul-platform/issues/304)의 구파일 지적을 다시 확인했다. 과거 노드 번호로 새 원본을 수정하지 않는다.

## 역할별로 달라지는 내용

| 역할·상태 | 완성본에서 확인한 내용 | Android에서 지킬 경계 |
| --- | --- | --- |
| 환자·보호자 [기본](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-6666) · [두 번째](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-6838) · [세 번째](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-6915) | 동행 위치·동행일과 ‘동행 예약 시작하기’. 매니저의 매칭 현황·자격 서류 카드는 없다. | [고객 홈](../../app/src/main/res/layout/activity_client_home_figma.xml)의 예약 진입과 [이용내역 탭](../../app/src/main/res/menu/menu_client_bottom_navigation.xml)을 유지한다. |
| [일정 선택 중 이탈](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-6992) | ‘동행예약 계속하기’로 달라진다. | 작성 중인 신청과 접수된 예약을 구분한다. 이 대조만으로 임시 저장의 모든 경우를 통과 처리하지 않는다. |
| 매니저 [기본](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-7071) · [서류 등록 후](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-7155) | 호칭은 ‘매니저님’. 매칭 현황과 [매칭 탭](../../app/src/main/res/menu/menu_manager_final_navigation.xml)이 있다. 등록 후 추가 서류 카드가 사라진다. | [매니저 홈](../../app/src/main/res/layout/activity_manager_home.xml)에서 고객 예약 카드로 바꾸지 않는다. 탭이 있어도 미배정 환자의 열람 권한을 뜻하지 않는다. |
| [가입 심사 중](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-7233) | ‘매니저님’과 심사 진행 안내가 보인다. | 심사 중인 사용자를 승인된 매니저로 취급하지 않는다. |

7개 상태에서 다른 역할의 카드·호칭이 섞이는 문제는 재현되지 않았다. 양쪽의 공통 서비스 소개 문구는 매니저 전용 카드가 아니다. 예시 인물·일정은 계정이나 테스트 기준으로 가져오지 않는다.

## 권한은 기능을 실행할 때 확인

Page 1 텍스트 노드에서 ‘권한’, ‘주소록’, ‘저장공간/저장 공간’, ‘연락처 접근’, ‘전화 접근’, ‘카메라 접근’을 찾았으나 이전 파일의 필수 접근 안내에 해당하는 텍스트가 없었다. 이미지 속 글자, 다른 파일이나 OS 대화상자까지 검색한 결과는 아니다.

- [위치 화면](../../app/src/main/java/com/example/bodeul/ui/booking/BookingLiveLocationActivity.java)은 정밀 위치를, [매니저 가이드](../../app/src/main/java/com/example/bodeul/ui/manager/ManagerGuideActivity.java)는 대략적·정밀 위치를 요청하는 코드가 있다. 위치 기능의 사용 시점과 가입 필수 동의를 혼동하지 않는다.
- [디버그 선언](../../app/src/debug/AndroidManifest.xml)에만 녹음 권한이 있다. [녹음 컨트롤러](../../app/src/main/java/com/example/bodeul/ui/manager/ManagerGuideVoiceController.java)는 녹음 확인 뒤 권한을 요청한다. 운영 앱 전체의 필수 권한이 아니다.
- [공통 선언](../../app/src/main/AndroidManifest.xml)의 알림·위치 서비스 등과 런타임 권한 요청은 별개다. 공통·디버그 선언, 디버그 병합 결과와 앱 요청 코드에서 카메라·저장공간·전화·주소록을 가입 시 필수로 요구하는 경로는 확인되지 않았다.

Android 14 에뮬레이터에서 `ClientHomeFigmaPreviewTest`와 `ManagerHomeFigmaPreviewTest` 31건이 통과했다. 역할별 탭과 인증 실패·재진입 등 모의 상태의 회귀 검사이며, 실계정의 심사·예약 결과나 시스템 권한 팝업을 검증한 것은 아니다.

확인한 화면에는 고칠 대상이 없어 원본과 Android 권한을 바꾸지 않았다. 별도의 권한 시안이 있다면 해당 화면의 링크와 진입 경로로 다시 비교한다. [기능별 대조](../planning/screen-restructure-target.md)에서 남은 기능의 구현 범위를 확인한다.
