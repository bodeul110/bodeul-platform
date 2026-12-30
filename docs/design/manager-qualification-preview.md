# 매니저 자격 증빙 선택과 저장

- 작업 목적: [자격 서류 등록](figma-final-manager-documents-2026-11-17.md)에서 잘못 고른 원본이 즉시 업로드되지 않게 하고, [가입 화면](figma-manager-signup.md)의 첨부 수단을 로그인한 매니저에게도 제공한다.
- 선택한 방식: [파일·앨범·촬영 선택](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-14927) → [선택 결과 확인·다시 첨부](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-14675) → 서류 저장 → 검토 요청을 구분한다.
- 대안: 가입 검수에서 쓰는 촬영 썸네일을 원본으로 제출하거나, 서류를 업로드한 다음에만 확인하게 하는 방법은 피한다.
- 선택 이유: 현재 심사 계약을 유지하면서 업로드 전 개인정보 가림 및 서류 전체가 보이는지 확인할 수 있다. 검토 요청은 초안 저장과 별개다.
- 리스크: 선택 후 계정 변경과 촬영 원본 잔존을 막아야 한다. 미리보기와 저장 직전에 매니저 계정을 대조하고 원본·미리보기를 화면 상태 번들에 넣지 않는다.

## 적용 범위

매니저 홈의 등록과 마이페이지의 관리 화면이 동일한 [등록 화면](../../app/src/main/java/com/example/bodeul/ui/manager/ManagerDocumentRegistrationActivity.java)을 사용한다. 파일과 앨범은 시스템 선택기로 접근하며 기기 저장소 영구 읽기 권한을 추가하지 않는다. 재선택을 취소하거나 해석에 실패하면 이전 미리보기를 유지한다. 미리보기는 원본 비율을 유지하며 화면 캡처를 차단한다.

[촬영](../../app/src/main/java/com/example/bodeul/ui/manager/QualificationDraft.java)은 앱 내부 전용 캐시의 임의 파일 하나를 외부 카메라에 전달한다. 취소·교체·업로드 완료·화면 종료 시 삭제하고, 프로세스 종료 시 남은 한 시간 이상 지난 임시 파일은 다음 서류 화면 진입 시 정리한다. 외부 카메라 앱 자체의 보관 정책은 제어하지 않는다.

간호사 면허 또는 직무 자격 증빙 **1종**만 허용한다. JPEG·PNG·WebP 10MiB 이하이며 신분증·범죄경력회보서·건강 원본은 수집하지 않는다. 가입 검수용 사진을 실제 심사에 자동 전송하지 않는다. 관리자 웹·서버·저장소 규칙·심사 권한은 바뀌지 않는다.

## 검증 범위

[ManagerDocumentsFigmaTest](../../app/src/androidTestDebug/java/com/example/bodeul/debug/ManagerDocumentsFigmaTest.java)는 합성 이미지와 대체 저장소로 파일 선택 취소, 재선택, 화면 복원, 잘못된 파일, 계정 전환, 중복 결과, 촬영 파일 정리, 업로드·초안·검토를 구별한다. 실제 외부 카메라, Firebase 원본 저장, 관리자 심사 결과는 별도로 확인한다.
