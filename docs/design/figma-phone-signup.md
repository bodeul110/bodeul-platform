# 휴대폰 번호 확인과 이메일 회원가입

- 작업 목적: [이용자](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-13690)와 [매니저](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-14026) 가입에 공통인 번호 확인, 이메일, 비밀번호, 약관, 완료를 연결한다.
- 선택한 방식: 기존 Firebase Auth SDK로 6자리 코드를 확인하고 같은 UID에 이메일 자격 증명을 연결한다. 약관 원문과 발송 설정이 확정되기 전에는 로컬 Auth·Firestore 에뮬레이터를 명시한 디버그 빌드만 사용한다.
- 대안: 고정 코드로 성공 처리하거나 문자 인증 전에 이메일 계정부터 만들면 잘못된 코드와 기존 계정 충돌을 실제 순서로 검증할 수 없다.
- 선택 이유: [MVP v2.2](https://app.notion.com/p/MVP-v2-2-3c04849099028125b37dfbc13ed19be4)의 인증 기반은 Firebase Auth다. [개발 정책](https://app.notion.com/p/3c448490990280dc8237d9963a47a475)과 팀 문서에서 별도의 휴대폰 본인확인 계약을 찾지 못했다. 지금은 발송 비용과 실데이터 없이 계정 연결을 검증한다.
- 리스크: 번호 소유 확인은 실명·연령·매니저 자격 확인이 아니다. 문자 인증만으로 서비스 권한을 부여하지 않는다. [보관 정책](https://app.notion.com/p/v1-0-3c6484909902813a8c92d6272c6669dc)의 본인인증 결과와도 구별하며 인증번호·세션·비밀번호를 프로필이나 로그에 적지 않는다.

## 반영한 흐름

| 구간 | 동작 |
| --- | --- |
| 회원 유형 | 기존 이메일 로그인 화면의 가입 시트에서 매니저 또는 이용자를 선택한다. 이용자는 환자와 보호자를 명시적으로 구분한다. 관리자는 가입할 수 없다. |
| [번호 확인](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-13921) | 국내 010 번호를 확인한다. 발급 응답부터 3분, 재전송 대기 30초, 번호 확인 후 가입 유효시간 10분이다. 뒤의 두 값은 검수 설정이다. 번호 변경·재전송 시 이전 인증 세션을 폐기한다. |
| [이메일](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-13857)과 [비밀번호](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-13836) | 이메일 형식, 8자 이상, 두 입력의 일치를 확인한다. 중복 이메일은 실제 연결 시점에만 판정하고 주소를 다시 받는다. 비밀번호와 코드는 화면 상태에 저장하지 않는다. |
| [매니저 사진·자격 증빙](figma-manager-signup.md) | 매니저만 사진과 필수 증빙을 확인한 뒤 약관으로 이동한다. 통합 개발 앱에서는 선택 증빙 3종과 가입 후 이 기기에서 24시간 동안 축소본을 불러오는 옵션이 있다. 가입만으로 심사 요청이나 공개가 이루어지지 않는다. |
| [약관](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-14350) | 개인정보처리방침·서비스 이용약관·민감정보·위치 4개 필수, 추가 수집·프로모션 2개 선택. 전체 동의와 개별 체크를 동기화한다. 원문이 없는 상세는 검수용이라는 안내만 표시한다. |
| [완료](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-14339) | 같은 UID에 이메일·비밀번호를 연결하고 로컬 프로필, 약관 선택과 기록 시각을 저장한다. 인증 메일 요청 후 보조 세션을 종료한다. 기존 번호 가입은 중단하고 다른 사람의 계정에 이메일을 연결하지 않는다. |

## 로컬에서 재현

일반 빌드에는 기존 가입·인증·로그인 절차가 유지된다. 아래 명령은 별도 Android 테스트 기기와 테스트용 체크아웃에서만 실행한다. 로그인에 쓰는 프로필은 그대로 두고, 가입 검수에는 별도 이름의 Firebase 앱과 `demo-bodeul-signup`만 쓴다. **가상 번호와 가상 이메일만 사용한다.** 운영·개발 프로젝트 설정이나 실제 문자 발송이 필요 없다.

저장소 루트의 첫 번째 창에서 실행한다.

```powershell
firebase emulators:start --only auth,firestore --config firebase.signup.json --project demo-bodeul-signup --non-interactive
```

두 번째 창에서 `$device`에는 실제 테스트용 에뮬레이터 ID를 적는다.

```powershell
$device = "emulator-5596"
adb -s $device reverse tcp:9909 tcp:9909
adb -s $device reverse tcp:8919 tcp:8919
.\gradlew.bat assembleDebug assembleDebugAndroidTest -PbodeulPhoneSignupEmulator=true --console=plain
adb -s $device install -t -r app/build/outputs/apk/debug/app-debug.apk
adb -s $device install -t -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s $device shell am instrument -w -e class com.example.bodeul.debug.PhoneSignupTest com.example.bodeul.test/androidx.test.runner.AndroidJUnitRunner
```

수동 확인은 로그인 → 회원가입 → 유형 선택에서 시작한다. [Firebase Auth 에뮬레이터](https://firebase.google.com/docs/emulator-suite/connect_auth)의 첫 번째 창에 표시되는 일회용 코드로 확인한다. 자동 테스트는 로컬 REST 응답에서만 코드를 얻는다. 로그나 화면을 공유하지 않는다. 테스트 종료 시 첫 번째 창을 Ctrl+C로 닫고 두 포트의 `adb -s $device reverse --remove tcp:포트`를 각각 실행한다. 다음 일반 빌드에서는 프로젝트 속성을 빼고 빌드한다.

## 실제 사용 전 남은 범위

- 이 검증 계정은 일반 앱의 로그인 계정이 아니다. [Firebase 휴대폰 인증](https://firebase.google.com/docs/auth/android/phone-auth) 사용 여부, 국내 발송 설정·비용 한도·오용 방지와 번호 전송 전 고지를 확인한다. 별도 계약 없는 실명·연령·명의 검증으로 확대하지 않는다.
- 임시 전화 계정은 가입 취소 시 정리한다. 프로세스 강제 종료, 연결 후 프로필 저장 중단, 약관 원문·버전·철회, 인증 수단 추가에 따른 계정 복구 및 서버 측 권한 검증은 실서비스 연결 전에 처리해야 한다.
- 이름은 임의로 만들지 않는다. 기존 첫 로그인 프로필 보완과 매니저 심사 경로는 변경하지 않았다. 매니저 사진·범죄경력 서류 원본 수집, 실제 이메일 수신 및 일반 로그인 연계는 이번 검증에 포함하지 않는다.
- 서버·관리자 웹·공용 DB·Firebase Rules는 변경하지 않는다. 로컬 `signupConsent` 선택값이 위치·건강정보 조회나 매니저 승인의 근거가 되지 않는다.

## 최초 검증 결과 (#609)

사진·서류 단계 추가 후 검증은 [매니저 가입 기록](figma-manager-signup.md)을 따른다.

- `assembleDebug`, `assembleDebugAndroidTest`, `testDebugUnitTest`(641개), `:app:verifyReleaseAppCheckClasspath`, `node tools/android/check-environment-boundary.mjs`(4개) 통과. 일반 APK에서 전용 네트워크 리소스가 제외되고 활성화 플래그가 꺼지는지 확인했다.
- Android 14에서 [가입 시나리오](../../app/src/androidTestDebug/java/com/example/bodeul/debug/PhoneSignupTest.java) 5개를 확인했다. 잘못된 번호, 등록된 번호·이메일, 코드 오입력과 재발급, 화면 재생성, 8자·재입력, 약관 상세와 필수만 선택한 가입을 다뤘다. 375×812dp와 320×640dp·글자 150%에서 4개를 실행했고, 3분 경과 후 올바른 코드 거절은 작은 화면에서 별도로 확인했다.
- Auth와 Firestore 에뮬레이터에서 생성한 보호자·매니저 계정의 UID와 역할, 선택 동의 두 값, 기록 시각, 계정별 인증 메일 생성 여부를 확인했다. 환자 경로는 코드 재발급과 이전 화면 복귀까지 확인했다.
- 일반 빌드에서 로그인·회원 유형 회귀 테스트 18개 통과. 전체 `:app:lintDebug`는 기존 오류 29건으로 실패했다. 변경 파일에는 오류와 경고가 없다. 실기기, 실제 문자·메일, 외부 본인확인, 운영 환경은 검증하지 않았다.
