# Android 통합 개발 검수본

[S24 실기기 검증](../reports/2027-01-01-play-integrity-s24.md) · [Play Integrity 에뮬레이터 검증](../reports/2026-12-30-play-integrity-dev.md) · [이전 디버그 토큰 검수 결과](../reports/2026-12-30-integrated-dev.md)

- 작업 목적: 한 APK에서 환자·보호자·매니저의 같은 동행을 확인한다.
- 선택한 방식: 개발 Preview 전용 스위치로 검증 기능을 묶고, 환자 위치는 예약별 동의와 별도 시작을 모두 요구한다.
- 대안: 각 기능의 기본값을 켜거나 로컬 인증 모드를 같이 넣는 방식은 일반 앱과 인증 대상이 바뀔 수 있어 제외했다.
- 선택 이유: 검수용 단일 빌드를 재현하고 일반 Debug·Release 및 운영 데이터 접근 경계를 유지한다.
- 리스크: 서버가 지원하지 않는 경로, 기기 무결성 인증 실패, 동의 만료, 누락된 영상 때문에 화면만으로 동작을 보증할 수 없다.

## 빌드

개발 Firebase 설정과 로컬 공개 설정, 음성·원본 메타데이터를 제거한 내부용 영상 두 편을 준비한다.
저장소 밖의 배포·공개는 금지한다. 검수 영상은 추적하지 않는 `.tmp/integrated/assets/route-review` 아래
`clinic.mp4`, `entrance.mp4`로 둔다. `.\gradlew.bat assembleDebug -PbodeulIntegratedPreview=true --console=plain`으로 만든다.
통합 APK에는 개발 Firebase의 Play Integrity만 넣는다. 일반 Debug는 개발자용 디버그 토큰 방식을 유지한다.
로컬 휴대폰 인증 에뮬레이터와 이 빌드를 혼용하지 않는다.

설치 직후 길안내 영상을 준비하는 동안은 글과 지도를 먼저 표시한다. 준비가 끝나면 아직 열려 있는 해당 단계만 다시 확인해 재생 가능한 구간을 표시한다.

## 기기 자동 인증

- 목적: 내부 검수용 APK를 직접 배포할 때 기기마다 디버그 토큰을 등록하지 않는다.
- 방식: 통합 Debug와 Release에서 [동일한 초기화 코드](../../app/src/playIntegrity/java/com/example/bodeul/firebase/AppCheckInstaller.java)를 사용한다. 개발·운영 Firebase, 서버, 서명은 별개로 유지한다.
- 대안: APK에 공통 디버그 토큰을 넣거나 서버 검증을 끄지 않는다. 두 방식 모두 검수 기기와 그 외 요청을 구별하지 못한다.
- 이유: 일반 Debug에서만 디버그 SDK를 포함하고, 통합본은 빌드 시 런타임 의존성까지 검사한다. 토큰 발급 실패 시 디버그 방식으로 우회하지 않는다.
- 리스크: 인증된 실제 Android 기기와 Google Play 서비스, 프로젝트 연결이 필요하다. 에뮬레이터의 설치 성공이나 기존 토큰이 남은 기기의 로그인을 자동 인증 성공으로 간주하지 않는다.

개발 Firebase의 직접 설치 조건은 [공식 가이드](https://firebase.google.com/docs/app-check/android/play-integrity-provider)에 따라 Play 스토어 인식·라이선스 요구 없이 기기 무결성(`MEETS_DEVICE_INTEGRITY`)을 요구한다. 서명 SHA-256 등록 외에 Play Console의 앱 무결성에서 개발 Cloud 프로젝트 연결도 확인한다. 운영 설정은 변경하지 않는다.

## 실기기 확인

인증 이력이 없는 테스트 휴대폰에 APK를 직접 설치한다. 로그인 전에는 새 토큰 발급을 확인하고, 이후 각 역할로 로그인한 상태에서 예약 알림과 채팅 활동을 조회한다. 일반 API는 관찰 모드로 통과할 수 있어 근거로 쓰지 않는다. 데이터 삭제나 토큰 공유는 필요 없다.

계측에는 같은 옵션으로 빌드한 `assembleDebugAndroidTest`와 [인증 검사](../../app/src/androidTestDebug/java/com/example/bodeul/debug/IntegratedAppCheckTest.java)를 사용한다. 아래 명령은 테스트용 기기 한 대만 연결하고 앱과 계측 APK를 설치한 상태를 전제로 한다. 두 번째 명령의 역할은 실제 로그인에 맞게 `PATIENT`, `GUARDIAN`, `MANAGER` 순으로 바꾼다. 인자 없이 건너뛴 온라인 검사는 성공으로 세지 않는다.

```powershell
adb shell am instrument -w -e integrityProbe fresh -e class com.example.bodeul.debug.IntegratedAppCheckTest#freshTokenWithoutLogin com.example.bodeul.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -e integrityProbe PATIENT -e class com.example.bodeul.debug.IntegratedAppCheckTest#signedInProtectedReads com.example.bodeul.test/androidx.test.runner.AndroidJUnitRunner
```

## 계정 전환

로그인과 프로필 조회 사이에 로그아웃하거나 계정을 바꾸면 이전 요청이 새 계정을 로그아웃시키거나 다른 역할의 프로필을 반환할 수 있다. 캐시와 조회 응답을 현재 Firebase UID와 비교한다. 최초 조회와 서버 재조회가 모두 불완전한 경우에만 1초 뒤 같은 UID로 한 번 더 조회한다. 끝까지 유효하지 않으면 로그아웃하고 기존 역할 검사와 이메일 인증은 그대로 둔다. 누락된 프로필을 임의로 만들거나 이전 계정의 캐시로 대체하지 않는다.

## 같은 예약으로 확인하기

1. [매니저](manager-qualification-preview.md): 홈의 서류 등록 또는 마이페이지에서 자격 증빙을 확인한다. 새로 제출할 때는 파일·앨범·촬영을 선택한 뒤 미리보기에서 확인한다. 초안 저장과 검토 요청은 별개다. 이미 승인된 계정으로 재제출하지 않는다.
2. [보호자·환자](figma-role-home-entrypoints.md): 보호자가 대리 예약을 작성하고 환자가 승인한 뒤 보호자가 신청한다. 환자는 예약 상세에서 공유할 항목을 별도로 선택한다. 대리 예약 승인만으로 위치나 리포트가 공개되지 않는다.
3. 매니저: 승인된 계정으로 같은 예약을 매칭하고 동행을 시작한다. 서울대학교병원 신경과의 내부 검수용 가이드를 적용한 예약에서 길안내 두 편을 확인할 수 있다.
4. 환자: 진행 중인 예약에서 보호자 정보공유의 예약 정보와 위치에 동의한다. 예약 상세의 위치 화면에서 전송을 시작하고 위치 권한을 허용한다. 앱을 백그라운드로 보내거나 화면을 벗어나면 전송이 멈춘다.
5. 보호자: 다른 기기에서 같은 예약의 위치 화면을 연다. 환자 기기의 최근 한 지점을 확인한다. 보호자 기기에는 위치 권한이 필요 없다. 한 기기에서 로그아웃해 역할을 바꾸면 환자 화면을 벗어나므로 동시 검증에는 두 기기를 쓴다.
6. 매니저: 동행 단계를 진행하고 환자 최종 확인 후 종료와 일지 작성을 완료한다. 환자는 리포트를 조회하고 PDF 내보내기를 선택할 수 있다. 리포트 공유에 동의한 보호자는 조회만 가능하다.

## 위치 갱신과 중단

환자 기기는 약 1분마다 새 좌표를 전송하고, 보호자 화면은 15초마다 [개발 서버](patient-location-preview.md)를 다시 조회한다. 채팅 동의가 없어도 위치를 조회할 수 있다. 기존 매니저 좌표 API는 사용하지 않는다.

보호자 화면에서는 위치가 만료되면 지도에서 좌표만 지우고 다음 정기 조회를 기다린다. 기기 시계가 빨라도 즉시 재조회하지 않는다. 조회 실패 때도 좌표를 지우고 15초 간격으로 두 번까지 재시도한 다음 수동 확인을 기다린다.

공유 중단 직후에 다시 시작하면 이전 공유의 전송 제한이 남을 수 있다. 첫 전송이 충돌했을 때만 같은 공유가 여전히 유효하고 좌표가 비어 있는지 확인한다. 이 조건과 만료 여유가 충족되면 한 번 기다렸다가 새 위치를 얻는다. 중단하거나 화면을 벗어나면 예약된 요청도 취소한다. 중단 요청이 서버에 도달하면 좌표를 지우고, 연결이 끊겨도 마지막 수신 후 2분이 지나면 조회할 수 없다.
