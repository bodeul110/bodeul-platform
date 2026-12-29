# 시작 화면과 유형 선택

- 작업 목적: 매니저가 미리 선택된 구 화면 대신 [완성본 시작 화면](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-12337)에서 로그인과 가입을 시작한다.
- 선택한 방식: [로그인](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-13671)의 회원가입은 [유형 선택 시트](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-14318), 빠른 시작은 [유형 선택 화면](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-13775)을 사용한다. 두 화면은 같은 카드와 문구를 사용한다.
- 대안: 기존 첫 화면에서 매니저 또는 환자·보호자를 고르고 다음 버튼을 한 번 더 누르는 방식.
- 선택 이유: 기존 회원은 가입 절차를 거치지 않고 로그인할 수 있다. 인증 시에는 선택한 역할과 저장소 프로필을 기존대로 대조한다.
- 리스크: 소셜 로그인의 신규 프로필은 역할을 미리 알아야 생성할 수 있다. 계정 유형을 임의로 정하지 않으며, 사용자 선택만으로 매니저 심사나 관리자 인증을 통과시키지 않는다.

## 진입과 인증

| 시작점 | 화면 이동과 처리 |
| --- | --- |
| 이메일로 시작하기·로그인하기 | [시작 화면](../../app/src/main/java/com/example/bodeul/ui/auth/RoleSelectionActivity.java)에서 같은 [로그인 화면](../../app/src/main/java/com/example/bodeul/ui/auth/LoginActivity.java)으로 이동한다. 일반 로그인은 요청 직전에 환자·보호자·매니저 중 하나를 고른다. 취소하면 요청하지 않는다. |
| 로그인 화면의 회원가입 | [유형 선택 시트](../../app/src/main/java/com/example/bodeul/ui/auth/RegistrationTypeSheet.java)에서 환자 또는 보호자를 선택하면 기존 가입 폼에 두 역할을 표시한다. 매니저는 해당 역할로 고정한다. 가입 후 기존 이메일 인증·재전송 절차를 유지한다. |
| 카카오·Google 빠른 시작 | [유형 선택 화면](../../app/src/main/java/com/example/bodeul/ui/auth/QuickStartRoleActivity.java)에서 매니저 또는 환자·보호자를 고른다. 후자는 실제 역할을 한 번 더 구분한다. 인증 중 중복 요청은 차단하고 결과는 [기존 분기](../../app/src/main/java/com/example/bodeul/ui/auth/AuthFlowRouter.java)로 보낸다. |

두 유형 선택 화면은 [동일한 레이아웃](../../app/src/main/res/layout/include_entry_types.xml)을 쓴다. 큰 글자에서는 카드를 늘리고, 시트의 닫기와 전체 화면의 뒤로 가기는 스크롤 영역 밖에 둔다. 시작 화면의 버튼과 로그인 링크에는 기존 필수 텍스트 대비 기준을 적용한다.

## 연동 범위

스플래시의 기존 세션 판별과 권한 안내, 관리자 전용 로그인, 매니저 심사는 변경하지 않았다. Android 화면 변경이며 서버·DB·Firebase 설정에는 변경이 없다.

시안의 [이용자](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-13690)·[매니저](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-14026) 휴대폰 번호 확인은 [단계별 가입 검증 빌드](figma-phone-signup.md)에서만 동작한다. 기존 이메일 인증을 본인인증 완료로 간주하지 않는다. Apple은 미지원 안내만 표시하고 Naver는 기존 설정을 따른다.

## 검증

- 디버그 앱과 테스트 APK 빌드, 단위 테스트 636개, Release App Check 의존성 검사, 개발·운영 주소 혼입 차단 4건을 통과했다.
- Android 14 에뮬레이터에서 [유형 선택 테스트](../../app/src/androidTestDebug/java/com/example/bodeul/debug/MemberEntryFigmaTest.java) 5개와 [로그인 회귀 테스트](../../app/src/androidTestDebug/java/com/example/bodeul/debug/LoginFigmaPreviewTest.java) 13개를 통과했다. 320×640dp·글자 150%에서도 신규 5개를 다시 통과했다.
- [비밀번호 변경](../../app/src/androidTestDebug/java/com/example/bodeul/debug/AccountPasswordScreenTest.java) 회귀 테스트 6개도 같은 빌드에서 통과했다.
- 실제 앱 화면의 UI 트리와 캡처로 두 로그인 링크, 카카오·Google 유형 선택, Apple 미지원 안내, 시트 닫기·스크롤, 관리자 전용 로그인 구분을 확인했다. 약 375×812dp에서 로고 80dp, 소셜 버튼 50dp, 이메일 버튼 높이 56dp, 유형 카드 높이 약 107dp를 확인했다.
- 인증 요청은 테스트 저장소로 역할·중복 방지·오류 후 재시도·화면 재생성·가입 후 인증 안내를 검증했다. 실기기에서 외부 계정 인증이나 Firebase 회원 생성은 실행하지 않았다.
- 전체 `:app:lintDebug`는 변경하지 않은 예약·동의 등 다른 파일의 오류 29건으로 실패했다. 변경 파일의 오류는 없고, 기존 로그인 화면 배경의 중복 그리기 경고가 1건 있다.
