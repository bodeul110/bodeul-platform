# 개발 검수용 접수표와 처방전 읽기

- 작업 목적: [접수표 촬영](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-10944), [수령 기록](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-11627), [완료 내역](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-19210)을 연결한다.
- 선택한 방식: 통합 개발 APK에서 Google Play 서비스의 한글 인식 모듈을 사용한다. 명시된 대기번호·분 단위 대기시간 또는 약 이름과 표시 단위가 함께 있는 행만 후보로 남긴다. 확정 전에는 앱의 전송·저장 필드에 넣지 않는다.
- 대안: 접수표 사진과 처방 원본을 외부 OCR 서비스로 보내거나 인식 결과를 수정 없이 저장한다.
- 선택 이유: 개발 검수에 별도 전송·과금·새 저장소가 필요 없다. 원본은 기존 권한으로만 접근하고 기존 바코드와 직접 입력도 유지할 수 있다.
- 리스크: 촬영 품질과 병원 서식에 따라 빠지거나 잘못 인식할 수 있다. 결과는 합성 자료의 입력 보조에 한정한다. 기록자가 원본과 대조하고 수정 후 저장해야 한다. 용량 변경·복용 지시·건강 판단은 추정하지 않는다. 실제 문서 사용이나 운영 빌드 포함은 별도 검토한다.

[Android Text Recognition v2](https://developers.google.com/ml-kit/vision/text-recognition/v2/android)의 Play 서비스 방식으로 변경했다. `-PbodeulIntegratedPreview=true`로 포함되며 별도의 4KB 옵션이 필요 없다. 일반 개발·릴리스 빌드에는 한글 인식기를 넣지 않는다. 구형 번들 인식기의 네이티브 라이브러리를 제외하고 [16KB 페이지 정렬](https://developer.android.com/guide/practices/page-sizes)과 실제 실행을 각각 검사한다.

동행 화면에서 한글 인식기와 바코드 스캐너를 미리 요청한다. 직접 설치한 기기는 첫 다운로드에 인터넷과 Google Play 서비스가 필요하다. 준비 중에는 같은 사진으로 다시 읽거나 바로 입력할 수 있다. 입력 후 지운 값도 뒤늦은 인식 결과로 덮어쓰지 않는다. 승인된 세션·담당자·단계가 바뀌면 이전 후보를 사용하지 않는다.

원본이나 인식 전문을 로그, 백업, 화면 복원 상태나 새 DB에 저장하지 않는다. 기존 첨부 조회 시 Core API 인증과 단계·사용자·파일 일치 여부를 확인한다. 관리자 웹과 DB 계약은 변경하지 않는다.
