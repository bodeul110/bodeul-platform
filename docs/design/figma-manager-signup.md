# 매니저 가입 사진과 자격 서류

- 작업 목적: [휴대폰 가입](figma-phone-signup.md)에서 빠진 매니저 전용 두 단계와 기존 서류 제출 전 확인을 연결한다.
- 선택한 방식: 가입 중에는 메모리에서만 미리 본다. 통합 개발 앱에서는 동의하고 가입에 성공한 경우에 한해 사진과 증빙 축소본을 같은 계정의 다음 단계에서 불러올 수 있다. 저장·검토 요청·공개는 각각 다른 선택이다.
- 대안: 가입 도중 기존 사용자용 저장소에 업로드하면 이메일 중복·가입 취소 때 제출자와 연결되지 않은 원본이 남는다.
- 선택 이유: 가입과 동시에 서버로 전송하지 않아도 같은 기기에서 검수를 이어갈 수 있다. 필수 자격 심사와 가상 자료로만 검수하는 선택 자격은 분리한다.
- 리스크: [#313](https://github.com/bodeul110/bodeul-platform/issues/313)의 증빙 1종 원칙을 유지한다. 범죄경력·신분증·건강 원본은 받지 않고 사진 선택을 신원 확인이나 자격 승인으로 사용하지 않는다.

## 기준 화면

[프로필](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-14074)에서 [선택](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-14928) 후 [미리보기](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-14089), [자격 서류](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-14617), [업로드 주의사항](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-14929), [파일 선택](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-14927), [다시 첨부](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-14675), [약관](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-14956) 순이다.

## 적용 범위

| 경로 | 동작 | 보관·전송 |
| --- | --- | --- |
| 일반 앱 → [매니저 서류 등록·관리](figma-final-manager-documents-2026-11-17.md) | 종류 선택 → 개인정보 가림·전체 촬영·제출 범위 확인 → [파일·앨범·촬영 및 미리보기](manager-qualification-preview.md). 닫기나 뒤로 가기로 취소할 수 있다. | 서류 저장을 누르면 계정을 다시 확인하고 원본을 업로드한다. 검토 요청은 별도다. |
| [로컬 가입 빌드](figma-phone-signup.md#로컬에서-재현) → 매니저 | 비밀번호 → 프로필 이미지 → 자격 증빙 1종 → 약관 → 가입 완료. 프로필은 앨범·촬영, 서류는 파일·앨범·촬영 중 선택한다. | **샘플만 사용한다.** 촬영은 외부 앱이 돌려준 미리보기, 파일은 축소한 이미지로만 확인한다. 보들 앱은 선택한 원본·경로·미리보기를 파일이나 계정에 저장하지 않으며 서버로 전송하지 않는다. 실제 자격은 승인되지 않는다. |
| 통합 개발 앱 → 매니저 | 사진·필수 증빙 한 장씩, 요양보호사·간병사·치매교육 각 한 장 선택 가능 → 약관. | **가상 자료만 사용한다.** 기본값은 보관 안 함이다. 보관을 선택하면 가입 성공 후 [기기 내 임시 보관](../../app/src/main/java/com/example/bodeul/data/ManagerSignupDrafts.java)을 사용한다. |
| 로컬 가입 빌드 → 환자·보호자 | 비밀번호 → 약관 → 가입 완료 | 사진이나 서류를 요구하지 않는다. |

- 파일·앨범은 JPEG, PNG, WebP, 최대 10MiB다. [이미지 판독](../../app/src/main/java/com/example/bodeul/data/SignupImageReader.java)에서 실제 바이트 수, 형식, 크기를 확인한다. 읽기 실패나 재선택 취소 시 이전 미리보기는 유지한다.
- [가입 상태](../../app/src/main/java/com/example/bodeul/ui/auth/SignupViewModel.java)는 회전 시 이미지만 유지하고 비밀번호를 다시 받는다. 이메일 입력으로 돌아가거나 인증 만료·가입 취소·완료 시 가입 양식의 메모리를 비운다. 가입을 마치지 않은 채 프로세스가 종료되면 복구하지 않는다.
- 통합 개발 앱의 가입 축소본은 사진·선택 증빙은 긴 변 192px, 필수 증빙은 768px 이하로 제한한다. 백업 제외 영역에서 계정·용도별로 암호화한다. 생성 후 24시간이 지났거나 기기 시각이 생성 전이면 읽지 않고 앱 시작 시 만료 파일을 정리한다. 원본이나 선택 경로는 저장하지 않는다.
- 이메일 확인 후 같은 계정에서 불러온다. 필수 서류는 등록 화면에서 확인·저장하고 검토 요청은 따로 한다. 승인 후 [프로필 사진](manager-portrait-and-samples.md)을 편집하거나 [선택 자격](preview-qualification-reviews.md)을 검수 요청할 수 있다. 배지 공개는 해당 제출본에 동의하고 관리자가 승인한 경우만 가능하다. 선택 자격 검수로 필수 심사나 매칭 권한을 바꾸지 않는다.

## 검증과 한계

[통합 개발 앱의 최신 검사](../reports/2027-01-03-figma-final-interactions.md)와 아래 초기 로컬 가입 빌드 결과를 구분한다.

### 초기 로컬 가입 빌드

- 일반·가입 검증 빌드와 테스트 APK 빌드, 단위 테스트 641건, 릴리스 App Check 의존성 검사와 개발·운영 설정 분리 검사 4건을 통과했다. 일반 빌드에서는 휴대폰 가입이 꺼져 있다.
- Android 14 에뮬레이터의 일반 빌드(375×812dp)에서 [서류 등록·관리](../../app/src/androidTestDebug/java/com/example/bodeul/debug/ManagerDocumentsFigmaTest.java) 14건, 로그인·회원 유형 18건, [이미지 판독](../../app/src/androidTestDebug/java/com/example/bodeul/debug/SignupImageReaderTest.java) 4건이 통과했다. 320×640dp·글자 150%에서도 신규·교체 시 주의사항 확인과 취소를 재검증했다.
- 로컬 Auth·Firestore로 [가입 시나리오](../../app/src/androidTestDebug/java/com/example/bodeul/debug/PhoneSignupTest.java) 6건을 작은 화면에서 통과했다. 두 화면 크기에서 사진 선택, 서류 재첨부 취소 시 기존 이미지 유지, 화면 재생성 후 비밀번호 재입력을 확인했다. 보호자는 이미지 단계 없이 가입하고, 등록된 번호·이메일과 만료된 코드는 거절된다.
- 촬영은 테스트용 미리보기, 파일은 임시 이미지의 콘텐츠 URI로 검증했다. 실기기 카메라·시스템 앨범, API 24~27의 JPEG 회전 보정, 실제 문자 발송·서류 업로드·관리자 심사는 검증하지 않았다.
- 초기 `:app:lintDebug`의 오류 29건은 당시 결과다. 현재 빌드 검사 결과는 위 통합 개발 앱 기록을 따른다.
