# 로그인 전 비밀번호 찾기

- 작업 목적: 로그인 폼을 먼저 완성하지 않아도 [가입 이메일 입력](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-13708)부터 복구를 시작한다.
- 선택한 방식: 일반 앱은 기존 Firebase 재설정 메일을 보낸다. [6자리 입력](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-13764)과 [새 비밀번호 설정](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-13725)은 로컬 가상 메일함과 [개발 서버 인증](password-recovery-preview.md)이 같은 화면을 사용한다.
- 대안: 실제 이메일 인증 서비스 없이 앱에서 임의로 만든 6자리 코드만 비교하면 메일 소유를 확인할 수 없다.
- 선택 이유: 기존 재설정 링크와 가입 인증 메일 재전송을 보존하면서 실제 메일과 모의 발송을 분리한다.
- 리스크: 가상 메일함은 실제 이메일 인증 수단이 아니다. 발신 인증과 서버 설정을 끝내기 전에는 개발용 코드 발송을 켜지 않는다.

## 실제 동작

| 화면 | 동작 |
| --- | --- |
| [로그인](../../app/src/main/java/com/example/bodeul/ui/auth/LoginActivity.java) | 비밀번호 찾기 메뉴에서 재설정을 선택한다. 로그인 폼을 비워 둬도 된다. 별도의 가입 인증 메일 재전송과 [로그인 후 비밀번호 변경](account-password-change.md)은 그대로다. |
| [이메일 입력](../../app/src/main/java/com/example/bodeul/ui/auth/PasswordRecoveryActivity.java) | 일반 앱에서는 로그인 화면의 주소를 가져와 수정할 수 있고, 버튼을 누르기 전에는 발송하지 않는다. Firebase 미설정 데모에서는 발송할 수 없다고 표시한다. |
| 일반 앱 | [Firebase 재설정 메일](https://firebase.google.com/docs/auth/android/manage-users#send_a_password_reset_email)을 요청하고 메일의 링크에서 변경하도록 안내한다. 가입 여부를 단정하지 않는다. 로그인하러 가기를 누르면 주소를 돌려주고 이전 비밀번호 입력은 비운다. |
| [다시 받기](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-13743) | 재요청은 30초 뒤에 가능하다. 화면 재생성으로 시간이 초기화되지 않는다. 주소를 수정하면 이전 요청의 화면 상태를 폐기한다. |
| [개발 인증 메일 빌드](../operations/firebase/preview-email-recovery.md) | 개발 앱 증명과 서버 검증을 거쳐 Resend로 6자리 번호를 보낸다. 성공하면 새 비밀번호는 앱에서 Firebase에만 제출한다. 운영 빌드에는 이 기능이 없으며 발송 설정은 기본적으로 꺼져 있다. |
| [로컬 검수 빌드](../operations/firebase/local-password-recovery.md) | 3분 이내에 6자리 코드를 확인한다. 다시 발급하면 이전 코드는 무효다. 확인한 주소와 Firebase가 반환한 주소가 같을 때만 새 비밀번호를 입력할 수 있다. 8자 이상·두 입력 일치 후 확인하고 자동 로그인 없이 복귀한다. |

[화면 상태](../../app/src/main/java/com/example/bodeul/ui/auth/PasswordRecoveryViewModel.java)는 회전 시 현재 단계와 기한을 기억한다. 코드와 비밀번호는 다시 입력한다. 긴 힌트는 입력란이 좁을 때만 짧게 바꾼다. 앱 프로세스가 종료되면 인증부터 다시 시작한다.

## 확인

일반 디버그 빌드에서 로그인·가입 진입·복구·계정 비밀번호 변경 화면 테스트 26건을 통과했다. [로컬 검수 결과와 재현 방법](../operations/firebase/local-password-recovery.md#자동-검증)에는 실제 메일 대신 가상 계정으로 확인한 범위를 구분했다.
