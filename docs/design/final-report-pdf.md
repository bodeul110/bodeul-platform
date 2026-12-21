# 최종 리포트 PDF 저장·공유

[개발 환경 검증 결과](../reports/2026-12-22-final-report-export.md) · [기능별 대조](../planning/screen-restructure-target.md)

[환자·보호자 화면](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-19303)의 하단 `PDF 리포트 저장`·`가족에게 공유`와 [공유창](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-16440)을 기준으로 한다. [매니저 화면](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-11317)에 있는 버튼은 종료 후 권한을 넓히는 근거로 사용하지 않는다.

## 설계 판단

- 작업 목적: 환자가 본인의 완료 리포트를 기기에 보관하거나 직접 선택한 상대에게 전달할 수 있게 한다.
- 선택한 방식: Android가 기존 조회 경로에서 최신 리포트와 소유자를 다시 확인한 뒤 PDF를 생성한다. 위치 선택은 시스템 문서 생성기, 전달은 시스템 공유창이 담당한다.
- 대안: 서버에 파일을 저장해 외부 링크로 공유하거나 화면 전체를 캡처할 수 있다.
- 선택 이유: 현재는 기기에서 한 건씩 내보내면 된다. 별도 파일 저장소·공개 링크·수신자 계정 없이 긴 한글을 여러 쪽에 담을 수 있다.
- 리스크: 사용자가 저장한 파일과 수신 앱이 이미 복사한 사본은 회수할 수 없다. 이 점을 내보내기 전에 안내한다. 조회 동의를 재전달 권한으로 간주하지 않는다.

## 권한 경계

| 사용자 | 기존 조회 | 저장·공유 |
| --- | --- | --- |
| 환자 | 본인 권한으로 다시 조회 | 본인의 완료 예약·동행과 준비된 최종 리포트가 일치할 때만 허용 |
| 보호자 | [예약별 정보공유 동의](../architecture/adult-patient-guardian-sharing-consent.md)와 서버의 현재 판정에 따름 | 조회 동의만으로 파일을 영구 보관하거나 타인에게 재전달할 수 없음 |
| 매니저 | 완료 이력에서 허용된 내용만 표시 | 종료 후 진료 원문 조회·파일 생성 모두 허용하지 않음 |

- 시스템 공유창의 대상은 실제 기기에서 선택한다. 보호자 관계나 동의를 자동으로 부여하지 않는다.
- PDF에 연락처·식별자·위치·채팅·첨부·녹음·초안을 자동 첨부하지 않는다. 진료 메모 등 자유 입력에 포함된 정보까지 익명화하는 기능은 아니다.
- [기존 리포트](figma-final-report-2026-11-15.md)의 새로고침·오류 복구와 예약 상세 이동을 유지한다. Core API, DB, 관리자 웹 및 기존 채팅 파일 공개 경로는 변경하지 않는다.

## 화면과 파일

- 기본 너비 375dp에서 좌우 여백 15dp, 버튼 너비 167dp, 간격 11dp, 최소 높이 56dp다. 글자를 키우면 버튼도 커진다. 브랜드 배경색은 유지하고 글자는 [기존 대비 기준](../../app/src/main/res/values/tokens_figma_final.xml)을 따른다.
- [화면](../../app/src/main/java/com/example/bodeul/ui/report/FinalReportActivity.java)은 조회 성공 시 본문을 먼저 표시한다. [소유자 확인](../../app/src/main/java/com/example/bodeul/data/coreapi/CoreApiReportExportAccess.java)은 같은 Firebase 로그인으로 Core API의 `/api/auth/me`에서 환자 역할과 예약 소유자의 Core 사용자 ID를 확인한다. 확인할 수 없으면 파일 버튼을 표시하지 않는다.
- [저장·공유](../../app/src/main/java/com/example/bodeul/ui/report/ReportExportController.java)는 사본을 회수할 수 없음을 먼저 알린다. 저장 위치를 고른 뒤 또는 공유를 확인한 뒤 다시 조회한다. 로그인·소유자·예약·동행·리포트가 처음과 같고, 예약과 동행이 완료 상태이며 리포트가 `READY`일 때만 새로 읽은 내용으로 생성한다. 문서 선택 중 화면이 재생성되면 저장을 중단한다.
- [A4 문서](../../app/src/main/java/com/example/bodeul/ui/report/FinalReportPdf.java)에는 날짜, 방문 병원과 진료과, 확정된 진료·복약·다음 방문·환자 최종 확인 항목, 완료 일지를 담는다. 일지 대신 화면에 표시될 수 있는 실시간 소식과 환자·매니저 이름은 제외한다. 32쪽을 넘으면 잘린 파일을 내보내지 않고 중단한다.
- [저장 위치 선택](https://developer.android.com/training/data-storage/shared/documents-files)은 Android의 `ACTION_CREATE_DOCUMENT`를 사용한다. 파일명을 식별자와 무관하게 제안하고, 전체 저장소 권한이나 지속 권한을 요구하지 않는다. 선택한 앱에 따라 기기 외부에 저장될 수 있다.
- [공유 제공자](../../app/src/main/java/com/example/bodeul/ui/report/ReportShareProvider.java)는 다른 앱에 공개하지 않고 사용자가 공유한 한 건에만 [임시 읽기 권한](https://developer.android.com/training/secure-file-sharing)을 준다. 5분 경과, 다음 공유, 로그아웃·계정 변경 또는 프로세스 종료 후에는 이전 주소로 새로 열 수 없다. 이미 열린 파일과 외부 앱이 만든 복사본은 이 제한의 대상이 아니다.
