# 통합 개발 APK 직접 설치 검증

[빌드·실기기 검사 절차](../design/integrated-dev-preview.md) · [이전 디버그 토큰 검수](2026-12-30-integrated-dev.md)

**판정: 실기기 검증 대기.** 기기별 디버그 토큰을 쓰지 않는 통합 APK를 만들었으나, 새 에뮬레이터에서 App Check 발급이 거절돼 전체 기능 검수용으로 확정하지 않았다.

## 확인한 범위

- 대상: `BoDeul-Dev-PlayIntegrity-20261230.apk`, 개발 Firebase와 Preview Core API. 기존 APK와 같은 개발 서명이며 개발 Firebase에 등록된 SHA-256과 일치한다.
- 개발 프로젝트에서 Play Integrity API가 활성화돼 있다. 스토어 앱 인식과 라이선스는 필수가 아니며 기기 무결성은 `MEETS_DEVICE_INTEGRITY` 이상을 요구한다. 운영 설정, 서버 검증 방식, 디버그 토큰 등록 목록은 변경하지 않았다.
- 일반 Debug 빌드와 통합 개발 빌드 성공, 단위 테스트 641건 통과. 통합 개발·Release 런타임 의존성 검사 통과. 통합 APK에서 Play Integrity 초기화, 토큰 자동 갱신, 디버그 공급자 제외와 길 안내 영상 두 편을 확인했다.
- 기존 앱 데이터가 없는 Google Play 이미지(API 37)에서 APK를 직접 설치했다. 아래 결과는 화면 모의 데이터가 아니라 개발 서버 응답 기준이다.

| 확인 항목 | 결과 |
| --- | --- |
| 로그인 전 새 App Check 토큰 요청 | Firebase HTTP 403, `App attestation failed` |
| 환자·보호자·매니저 로그인 및 프로필 | 세 역할 모두 성공 |
| 환자 예약 목록·보호자 리포트·매니저 증빙 조회 | 성공 |
| 세 역할의 예약 알림 및 채팅 활동, 매니저 매칭 조회 | 총 7건 HTTP 401 |
| 실시간 위치·결제·동행 종료까지의 연속 흐름 | 이번 APK에서 미검증 |

## 남은 확인

일부 API는 관찰 모드라 로그인·조회만으로 자동 인증 성공을 판정할 수 없다. 에뮬레이터의 403만으로 원인을 특정하지 않는다. [Firebase의 직접 배포 조건](https://firebase.google.com/docs/app-check/android/play-integrity-provider)과 Play Console의 개발 프로젝트 연결을 대조하고, 디버그 토큰 등록 이력이 없는 Google Play 인증 실기기에서 새 토큰 발급과 보호된 API를 먼저 확인한다. 이후 역할별 전체 동행과 위치·증빙 흐름을 확인한다. 운영 데이터 또는 실제 과금은 사용하지 않는다.
