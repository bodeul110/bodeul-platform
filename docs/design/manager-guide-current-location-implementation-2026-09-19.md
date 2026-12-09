# 매니저 동행 가이드 현재 위치 확인 구현 기록

## 목적

내부 테스트에서 요청한 “카카오맵 연결 후 현재 자신의 위치 확인”을 매니저 동행 가이드의 상봉 단계에 추가한다.

## 적용 범위

- `MEETING_CONFIRMATION` 단계에서만 `내 현재 위치 확인하기` 버튼을 노출한다.
- 버튼을 누른 시점에만 전경 위치 권한을 확인하고 기기의 현재 위치를 한 번 읽는다.
- 확인한 좌표는 기존 앱 내부 카카오 지도에 마커로 표시하고 해당 위치로 지도를 이동한다.
- 권한 거부, 위치 서비스 꺼짐, 시간 초과, 위치 확인 실패를 각각 안내한다.

## 데이터 경계

이 기능은 화면 표시용 위치 조회다. 좌표를 Core API, PostgreSQL, Firebase, 채팅, 로그에 저장하거나 전송하지 않는다. 기존 위치 공유·실시간 위치 공유 기능과도 연결하지 않는다.

## 선택 이유와 대안

외부 카카오맵 앱으로 이동하는 방식도 가능하지만, 현재 앱에는 이미 카카오 지도 SDK와 상봉 단계 지도 카드가 있다. 따라서 앱을 벗어나지 않고 필요한 시점에 한 번만 확인하는 방식을 선택했다. 지속 추적은 배터리·개인정보·운영 책임 범위가 커져 이번 MVP 범위에서 제외했다.

## 검증 항목

- 상봉 단계에서만 현재 위치 버튼이 표시되는지 확인한다.
- 권한이 없을 때 권한 요청 후 위치 표시가 이어지는지 확인한다.
- 권한 거부 및 위치 서비스 꺼짐 안내를 확인한다.
- 현재 위치를 표시해도 서버 세션 데이터가 바뀌지 않는지 확인한다.

## 후속 검증 기록

- PR #430은 9월 20일 병합됐다. API 24~29 위치 리스너 필수 콜백과 provider 상태 변경 회귀 테스트도 포함한다.
- [PR #410의 9월 22일 승인 리뷰](https://github.com/bodeul110/bodeul-platform/pull/410#pullrequestreview-5279057218)에서 Galaxy S24(Android 16), 실제 DEV 로그인·Core API의 병원·약국 표식, 현재 위치, 지도 이동·복귀·앱 재시작을 확인했다. 위치 공유·DB 위치 저장 없이 검사했고 임시 데이터 정리와 위치 권한 회수도 기록했다.
- 9월 24일에는 위 증적과 코드를 대조했으며 새 실기기 검증은 하지 않았다. 권한 거부·위치 서비스 OFF·시간 초과의 실제 화면 검증은 해당 성공 기록만으로 통과 처리하지 않는다. #424에서 구현 완료와 남은 확인을 구분한다.

## 2026-12-09 권한과 실패 상태 검증

상봉 화면에서만 전경 위치 권한을 요청한다. [Android 위치 권한 지침](https://developer.android.com/develop/sensors-and-location/location/permissions/runtime)에 따라 정확한 위치와 대략적인 위치를 한 번에 요청하고, 결과 배열 순서가 아닌 실제 허용 권한을 확인한다. 대략적인 위치만 허용하면 네트워크 위치만 사용하고 마커 안내도 구분한다. 공유·지속 추적에는 이 완화된 조건을 사용하지 않는다.

Android 14 격리 에뮬레이터에서 카카오 지도 SDK를 실제로 초기화하고 Android 권한 창·위치 서비스·앱 안내를 확인했다. 예약과 매니저는 로컬 합성 데이터이고, 성공 경로에는 에뮬레이터가 공급한 좌표만 사용했다.

| 계측 인자 | 준비 조건 | 확인 결과 |
| --- | --- | --- |
| `denied` | 전경 위치 미허용, 권한 창에서 거절 | 권한 필요 안내, 마커 없음 |
| `disabled` | 전경 정밀 위치 허용, 기기 위치 서비스 끔 | 위치 서비스 켜기 안내, 마커 없음 |
| `timeout` | 서비스 켬, GPS 테스트 제공자를 활성화하되 새 좌표·최근 대체 위치 없음 | 10초 후 재시도 안내, 마커 없음 |
| `precise` | 정밀 위치 허용, GPS 테스트 제공자에 합성 위치 설정 | 현재 위치 마커와 표시 안내 |
| `approximate` | 전경 위치 미허용, 네트워크 테스트 제공자에 합성 위치 설정, 권한 창에서 대략적인 위치만 허용 | 정밀 권한 미허용 상태에서 마커와 대략적인 위치 안내 |

각 경우에 버튼 재활성화, 같은 세션의 상봉 단계(순번 1), 백그라운드 복귀·화면 재생성 후 단계 유지, 위치 공유 꺼짐을 확인했다. 동일한 빌드에서 단위 테스트 566개, 기존 가이드 화면 계측 9개, 릴리스 App Check 의존성 검사도 통과했다. 개발·운영 DB 갱신이나 실제 휴대폰 GPS 오차를 검증한 결과는 아니다.

재실행은 스냅샷을 쓰지 않는 별도 Android 14 AVD에서만 한다. 다음은 ARM 변환을 지원하는 x86_64 AVD와 개발용 카카오 네이티브 키를 사용하는 예시다. 저장소 루트의 PowerShell에서 `adb devices`로 대상 에뮬레이터를 확인하고 `$serial`을 맞춘다. 빌드 명령에는 한글이 포함된 Windows 경로에서도 실행할 수 있도록 경로 검사 예외를 넣었다. 이 옵션은 해당 실행에만 적용되며 프로젝트나 전역 Gradle 설정은 바꾸지 않는다. 일반 화면 미리보기는 외부 지도를 초기화하지 않는다.

```powershell
$serial = 'emulator-5582'
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest "-Pandroid.overridePathCheck=true" --console=plain
adb -s $serial install -r -t --abi arm64-v8a app/build/outputs/apk/debug/app-debug.apk
adb -s $serial install -r -t --abi arm64-v8a app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s $serial shell pm list instrumentation com.example.bodeul
```

두 설치 명령이 각각 `Success`이고 마지막 출력에 `com.example.bodeul.test/androidx.test.runner.AndroidJUnitRunner (target=com.example.bodeul)`가 있어야 한다. 새 AVD에서는 위치 권한이 없는 상태로 아래 거절 사례부터 실행한다. 다른 사례는 위 표의 준비 조건을 맞춘 뒤 `denied`를 해당 인자로 바꾼다.

```powershell
adb -s $serial shell am instrument -w -e class com.example.bodeul.debug.ManagerGuideLocationDeviceTest -e guideLocationCase denied com.example.bodeul.test/androidx.test.runner.AndroidJUnitRunner
```

거절 사례의 정상 결과는 `OK (1 test)`다. 시간 초과는 합성 위치를 주입하기 전에 검증한다. 권한 창을 다시 검사할 때는 해당 AVD의 앱 위치 권한과 거절 이력을 초기화한다. 검증 후 테스트 제공자·모의 위치 허용을 해제하고 AVD를 종료한다.
