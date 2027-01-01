# 접수번호 스캔과 진료 답변

- 작업 목적: [접수·대기정보](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-11101)에서 대기번호를 인식해 [수정·재시도](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-10944)하고, [진료 보조](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-11931)에서 사전 질문마다 답변을 입력한다.
- 선택한 방식: [Google 코드 스캐너](https://developers.google.com/ml-kit/vision/barcode-scanning/code-scanner)의 기기 내 스캔 후 대기번호·시간만 검토하고 적용한다. 진료 답변은 환자 사전 질문 조회가 성공한 개발 검수 빌드의 수동 입력 모드에서만 편집하고 기존 진료 메모 저장을 사용한다.
- 대안: 자체 카메라·사진 업로드나 출처 불명의 스캐너 앱 호출, 사전 질문 원문을 진료 데이터로 복제하는 방식은 사용하지 않는다.
- 선택 이유: 별도 카메라 권한이나 원본 보관 없이 기존 직접 입력과 보호자 전송 확인 단계를 유지하고, 개발·운영 DB와 리포트 열람 권한을 변경하지 않는다.
- 리스크: Play 서비스나 스캐너 모듈이 없으면 수동 입력한다. 시스템 스캐너의 촬영 UI는 피그마 원본과 다르며 바코드 없는 인쇄물을 OCR로 읽지 않는다. 진료 메모 본문을 나중에 직접 수정하거나 덮어쓰면 그 내용이 바뀐다. 별도 영구 답변 이력을 만들지 않는다.

## 검수 범위

- 번호만 있는 바코드(예: `0511`, `A-12`), 또는 `대기번호 A-12 대기시간 35분`처럼 단위가 명확한 문구를 확인한다. URL·긴 식별자·환자번호 등 임의 원문은 기록하지 않는다. 대기인수를 대기시간으로 해석하지 않는다. 시간이 없으면 이전 시간을 지우고 직접 입력하도록 한다.
- 촬영 후 같은 담당자·동행·접수 단계와 이전 공유 내용이 유지됐을 때만 적용할 수 있다. 취소·오류는 기존 입력을 유지한다. 적용해도 자동 공유하지 않는다.
- 사전 질문은 [추가 정보 검수](booking-care-preview.md)에서 기존 조회 범위대로 표시한다. 질문별 답변은 질문 원문 없이 `[질문 1 답변] …` 형태로 진료 메모(합계 2,000자)에 반영한다. 수동 변경, 메모리 초안, 화면 회전, 미저장 경고, 저장 후 재조회는 같은 메모 기준이다. 저장 시 기존 메모 표시·리포트 경로를 따르며 보호자 전송문과 최종 제출문을 자동 변경하지 않는다.
- 단위 검사: `ReceptionTicketTest`, `ConsultationAnswerNoteTest`. 앱 검사: `ManagerGuideReceptionTest`(합성 인식 결과), `ManagerGuideQuestionsTest`(가상 배정), `ManagerGuideConsultationPreviewTest`, `VoiceDraftReviewTest`. 실제 종이 바코드·병원별 형식과 카메라 인식률은 별도 확인이 필요하다.
