# 개발 계정의 추가 로그인 수단

- 작업 목적: [이메일 가입자의 계정 관리](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-3461)에서 로그인 수단을 관리해도 기존 역할·예약·이름을 유지한다.
- 선택한 방식: 확인된 이메일과 비밀번호가 있는 동일 Firebase UID에만 재인증 후 제공자를 연결·해제한다. Apple은 연동 사실과 이메일 가리기를 명시하고 Firebase의 공급자 UI에서 별도 동의를 받는다. 카카오는 기존 단독 로그인 UID와 구분하고 별도 매핑이나 이메일 일치만으로 로그인 토큰을 발행하지 않는다.
- 대안: 소셜 계정과 같은 이메일로 보들 사용자를 찾아 권한을 병합하거나 로컬에 연동 스위치만 저장한다.
- 선택 이유: 현재 여러 사용자 역할과 과거 소셜 전용 UID가 공존한다. 기존 로그인 수단을 보존하고 Firebase가 확인한 공급자 정보만 사용하는 편이 예약 소유권과 마찰이 적다.
- 리스크: 외부 서비스 설정 전에는 열지 않는다. 실제 인증, 취소, 계정 전환, 연결·해제 후 재로그인은 당사자 검수 계정으로 별도 확인한다. 계정 삭제와 외부 제공자 동의 철회는 이 설정의 범위가 아니다. 처음 쓰는 Apple 계정은 인증 공급자가 새 Auth 사용자를 만들 수 있다. 보들 프로필 생성이나 접근을 허용하지 않고 앱에서 로그아웃한다. 실제 개통 전 신규 계정 처리 기준을 정해야 한다.

## 개발 전용 선행 조건

1. Apple: 개발용 Apple 서비스 ID·인증 리디렉션, Firebase의 Apple 공급자와 이메일 릴레이가 준비된 뒤 `-PbodeulAppleLoginPreview=true`를 통합 개발 빌드에만 적용한다. 기존 보들 회원의 추가 로그인용이며 가입 심사나 역할 선택을 우회하지 않는다.
2. 카카오: 같은 앱의 OpenID Connect, Firebase의 `oidc.kakao` 제공자 및 네이티브 ID 토큰의 발급자와 대상 설정이 필요하다. 개발 Functions에 카카오 개발자 콘솔의 숫자 **앱 ID**(`BODEUL_KAKAO_APP_ID`, REST 키·네이티브 키가 아님)를 설정한다. `BODEUL_KAKAO_OIDC_LINKS=true`와 앱의 `-PbodeulKakaoOidcPreview=true`는 이 설정을 검증한 뒤 사용한다. Firestore 프로필과 Auth의 기존 카카오 UID·공급자 조회 권한이 필요하다. 읽기 실패는 미가입으로 간주하지 않는다.
3. 카카오 로그인 시 이미 연결된 계정은 카카오 SDK가 받은 ID 토큰을 Firebase OIDC에 제시한다. 기존 계정에 연결된 카카오 정보로 새 커스텀 UID를 발급하지 않는다. 구버전 앱도 새 ID를 발급받지 못한다. 실제 연결 계정이 있으면 앱을 롤백해도 서버의 연결 검사 경계를 해제하지 않는다.
4. 인증 설정 변경·유료 서비스 전환·공급자 콘솔 변경·함수 배포는 별개다. 이번 작업은 코드와 합성 테스트를 준비하며 기존 앱의 인증 제공자 설정은 변경하지 않는다. 관리자 웹과 업무 DB에 추가 권한은 없다.

참고: [Firebase Android 계정 연결](https://firebase.google.com/docs/auth/android/account-linking), [OpenID Connect](https://firebase.google.com/docs/auth/android/openid-connect), [Apple](https://firebase.google.com/docs/auth/android/apple), [카카오 로그인](https://developers.kakao.com/docs/ko/kakaologin/android).
