# 비밀번호 찾기 로컬 검수

[로그인 전 비밀번호 찾기](../../design/figma-password-recovery.md)의 6자리 인증과 새 비밀번호 입력을 검수한다. **실제 이메일을 발송하지 않는다.** 일반 앱은 Firebase 재설정 링크를 사용한다. 가상 메일함은 배포하지 않으며 관리자 웹, 개발·운영 Firebase 또는 인증 규칙을 변경하지 않는다.

## 실행

테스트 전용 Android 에뮬레이터와 가상 이메일만 사용한다. 저장소 루트에서 첫 번째 PowerShell 창에 [로컬 회원가입](../../design/figma-phone-signup.md#로컬에서-재현)과 같은 환경을 띄운다.

```powershell
firebase emulators:start --only auth,firestore --config firebase.signup.json --project demo-bodeul-signup --non-interactive
```

두 번째 창에서 `$device`를 테스트 기기 ID로 바꾸고 실행한다.

```powershell
$device = "emulator-5596"
adb -s $device reverse tcp:9909 tcp:9909
adb -s $device reverse tcp:8919 tcp:8919
adb -s $device reverse localabstract:bodeul-recovery tcp:9910
.\gradlew.bat assembleDebug assembleDebugAndroidTest -PbodeulPhoneSignupEmulator=true --console=plain
adb -s $device install -r -t app/build/outputs/apk/debug/app-debug.apk
adb -s $device install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
```

세 번째 창에서 [가상 메일함](../../../tools/firebase/local-recovery-mailbox.js)을 실행한다. 앱은 기기 내부의 ADB 소켓으로만 가상 메일함에 접속한다. PC의 도구는 `127.0.0.1:9910`에서만 한 줄짜리 JSON 요청을 받으며 HTTP 서버를 열지 않는다. 메일함 입력은 터미널에서 직접 실행할 때만 가능하다. Firebase 에뮬레이터에 표시되는 링크와 코드가 포함된 로그는 공유하지 않는다.

```powershell
node tools/firebase/local-recovery-mailbox.js
```

1. 로컬 회원가입으로 `sample@example.invalid`처럼 소문자 영문으로 된 가상 계정을 만든다. 다른 프로젝트의 계정은 사용할 수 없다.
2. 이메일 로그인 화면에서 비밀번호 찾기 → 재설정을 선택한다. 같은 가상 주소를 넣고 **인증받기**를 누른다.
3. 세 번째 창에 해당 주소를 입력한다. 표시된 6자리를 앱에서 3분 이내에 확인한다. 30초 후 재발급하거나 5회 틀리면 기존 코드는 무효다.
4. 인증 후 10분 안에 새 비밀번호를 두 번 입력한다. 8자 이상이고 두 값이 같아야 한다. 변경 후 자동 로그인 없이 로그인 화면으로 돌아간다.

## 자동 검증

세 번째 창의 수동 메일함을 Ctrl+C로 종료하고 아래 명령으로 교체한다. 이때만 테스트가 가상 코드를 읽는 `/test-inbox`가 열린다.

```powershell
node tools/firebase/local-recovery-mailbox.js --instrumentation
```

두 번째 창에서 실행한다. 로컬 빌드에서 두 테스트가 모두 통과해야 한다. 일반 빌드는 가상 계정을 사용하는 테스트를 건너뛴다.

```powershell
adb -s $device shell am instrument -w -e class com.example.bodeul.debug.PasswordRecoveryTest com.example.bodeul.test/androidx.test.runner.AndroidJUnitRunner
npm --prefix tools/firebase run test:toolkit
```

Android 14 에뮬레이터에서 재발급 전 코드 거절, 회전 시 입력값 초기화와 대기 시간 유지, 비밀번호 길이·일치 검사를 확인했다. [계정 검증 테스트](../../../app/src/androidTestDebug/java/com/example/bodeul/debug/PasswordRecoveryTest.java)는 변경 직후 로그아웃 상태, 이전 비밀번호 거절, 새 비밀번호로 같은 UID 로그인까지 확인하고 임시 계정을 삭제한다. 기본 화면(375×812dp)과 작은 화면(320×640dp, 글자 크기 150%)에서 입력·재요청 안내를 확인했다. 실기기와 실제 메일 수신은 검증 범위에 포함하지 않았다.

## 종료

첫 번째와 세 번째 창을 각각 Ctrl+C로 종료한다. 두 번째 창에서 테스트용 연결을 해제하고 일반 앱을 다시 빌드한다. 설치된 앱도 일반 빌드로 되돌릴 때는 그 APK를 다시 설치한다.

```powershell
adb -s $device reverse --remove localabstract:bodeul-recovery
adb -s $device reverse --remove tcp:8919
adb -s $device reverse --remove tcp:9909
.\gradlew.bat assembleDebug --console=plain
```
