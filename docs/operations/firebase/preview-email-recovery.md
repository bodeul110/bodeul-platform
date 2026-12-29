# 개발 앱 비밀번호 찾기: 6자리 이메일 인증

[화면 기준](../../design/figma-password-recovery.md) · [선택 근거](../../design/password-recovery-preview.md) · [가상 메일함 검수](local-password-recovery.md)

일반 앱은 Firebase 링크 방식이다. 아래 개발용 발송은 서버와 앱에서 모두 명시적으로 켜야 한다. 관리자 웹과 운영 환경, 회원가입 인증 메일, 휴대폰 본인인증은 이 작업 범위가 아니다.

## 활성화 순서

1. 보들 공용 Resend에서 `auth.bodeul.kr`의 DKIM과 발송용 레코드가 모두 인증됐는지 확인한다. 루트 도메인이나 수신 메일 설정은 바꾸지 않는다.
2. [접근 권한 기준](../google-cloud-access-governance.md)에 따라 `bodeul-dev`의 개발 Core 실행 계정에만 기존 사용자 조회와 재설정 링크 생성 권한을 확인한다. [Firebase IAM](https://docs.cloud.google.com/identity-platform/docs/access-control)의 `firebaseauth.users.get`, `firebaseauth.users.sendEmail`이 필요하다. 비밀번호 직접 변경 권한은 추가하지 않는다.
3. Resend에서 해당 도메인에만 `Sending access`를 부여한 발송 키와 별도 난수 32바이트의 Base64 보호 키를 각각 Secret Manager에 등록한다. 실행 계정은 아래 두 비밀의 지정 버전만 읽는다. 앱·GitHub 변수에 원문을 넣지 않는다.
4. 승인된 개발 DB 마이그레이션으로 [V34](../../../core-api/src/main/resources/db/migration/V34__email_password_recovery.sql)를 적용한다. 운영 DB에는 적용하지 않는다. 실행 계정은 예약·활성화·소비 함수만 호출하며 관리자와 클라이언트에는 접근 권한이 없다.
5. `core-api-preview` 환경에 아래 **버전 번호**를 지정한 뒤 `BODEUL_EMAIL_RECOVERY_ENABLED=true`로 [Preview 배포](../../../.github/workflows/core-api-preview-deploy.yml)를 실행한다. 이 절차는 DB 변경과 별개다.
6. 개발 Firebase 설정이 있는 환경에서 `.\gradlew.bat assembleDebug -PbodeulEmailRecoveryPreviewEnabled=true --console=plain`으로 빌드한다. 로컬 가입 에뮬레이터와 함께 켤 수 없다.

| 환경 변수 | 개발 Secret Manager 항목 |
| --- | --- |
| `RESEND_API_KEY_VERSION` | `bodeul-core-api-preview-resend-api-key` |
| `RECOVERY_HMAC_KEY_VERSION` | `bodeul-core-api-preview-recovery-hmac-key` |

## 동작과 검증

- 로그인 전 개발 Android의 App Check가 두 POST 경로 모두에서 필수다. 인증 증명이 없거나 다른 프로젝트인 경우 계정 조회 전에 거절한다.
- `/api/auth/password-recovery/request`: 가입한 이메일·비밀번호 계정 중 활성 환자·보호자·매니저만 대상이다. 미가입·비활성·발송 실패에도 같은 형식으로 세션을 보낸다. 세션 응답은 실제 배달 증명이 아니다.
- 주소당 30초에 1건, 1시간 5건, 전체 24시간 90건의 **요청** 제한이 있다. 발송되지 않은 요청도 센다. 재요청이 수락되면 이전 번호는 무효다. DB에는 주소·UID·인증번호 원문 대신 각각의 확인값과 요청 상태만 저장한다. 24시간이 지난 요청은 다음 발급 시 정리한다.
- `/api/auth/password-recovery/verify`: 3분 이내, 최대 5회 시도한다. 요청 화면의 일회용 공개키에 묶인 번호를 한 번만 사용할 수 있다. 같은 UID와 역할을 재확인한 뒤 Firebase 재설정 정보를 해당 공개키로 암호화해 반환한다. 앱은 주소 일치 확인 후 10분 이내에 새 비밀번호를 Firebase에 직접 제출한다. 화면을 닫거나 프로세스가 종료되면 다시 인증한다.
- 로컬 DB 검증은 별도 PostgreSQL 17에서 `core-api` 기준 `bash db/verification/verify_email_recovery_migration.sh`를 실행한다. 로컬 검증용 postgres 비밀번호를 환경으로 제공한다. 동명 DB가 있으면 중단한다.
- 실제 검수는 수신 가능한 개발 QA 계정으로 발송·수신, 재발급 전 번호 거절, 새 번호 확인, 비밀번호 변경 후 이전 비밀번호 거절 및 같은 UID 로그인까지 확인한다. 메일 원문·인증번호·재설정 정보·개인 주소는 증적에 남기지 않는다.

## 검증 기록

- Android 14 에뮬레이터에서 일반 로그인·복구 등 화면 26건과 로컬 가상 메일함 2건, 개발 설정·입력·기기별 재설정 정보 보호 4건을 확인했다. Android 단위 테스트는 641건 통과했다.
- Core API 일반 검사 738건과 별도의 격리 PostgreSQL 검사 5건이 통과했다. 새 DB에 V1부터 V34까지 적용한 후 같은 번호의 동시 사용, 지연 도착·재발급, 만료, 주소별·전체 한도, 직접 접근 차단과 롤백·재적용을 확인했다.
- 발송업체 및 Firebase 연결은 서버 테스트에서 대체 객체로 확인했다. 개발 DB 적용, 실제 메일 수신과 개발 계정 재로그인, 실기기 검수는 이 결과에 포함하지 않는다.

## 중지와 복구

일반 링크 빌드로 돌아가고 `BODEUL_EMAIL_RECOVERY_ENABLED=false`로 개발 서버를 재배포한다. 이때 발송 비밀 두 개의 연결도 빠진다. 키 유출이 의심되면 발송 키를 즉시 폐기한다. 테이블 제거가 꼭 필요할 때만 최근 24시간 요청이 없음을 확인하고 [롤백 SQL](../../../core-api/db/rollback/V34__remove_email_password_recovery.sql)과 Flyway 이력을 담당자가 함께 검토한다. 운영 배포 또는 기존 데이터 변경으로 우회하지 않는다.
