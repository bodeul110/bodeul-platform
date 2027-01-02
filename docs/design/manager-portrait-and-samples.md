# 매니저 공개 사진과 추가 증빙 검수

- 작업 목적: 피그마 완성본의 [프로필](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-21439), [채팅](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-15194), [추가 자격](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-14617)과 [교체·삭제](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-14737)를 통합 개발 앱에서 가상 이미지로 검수한다.
- 선택한 방식: 공개에 동의한 매니저 사진, 본인용 회원 사진, 추가 자격 검수용 이미지, 정식 심사 서류를 각각 구분한다.
- 대안: 기존 계정 사진을 자동 공유하거나 모든 증빙을 공개 배지로 바꾸는 방법은 사용하지 않는다.
- 선택 이유: 현재 규모에는 작은 픽셀 배열 하나면 충분하며, 원본·외부 주소를 전송하거나 관리자 권한을 확대하지 않아도 된다.
- 리스크: 얼굴 사진 자체도 식별 정보다. 가상 검수 이미지로 한정한다. 운영 제공 전 별도 공개 동의·보관·삭제 기준과 실제 자격별 심사 계약이 필요하다.

## 공개 사진

승인된 매니저가 자기소개 편집에서 공개 범위를 확인하고 사진을 선택하거나 기본 이미지로 바꾼 뒤 **수정하기**로 확정한다. 앱은 가운데를 정사각형으로 잘라 56×56 RGB565 픽셀만 내보낸다. [본인 사진](profile-portrait-preview.md)과 증빙은 사용하지 않는다.

[V41](../../core-api/src/main/resources/db/migration/V41__preview_manager_portraits.sql)은 개발용 사진 6,272바이트를 한 매니저당 한 행으로 보관한다. 기존 프로필 수정 경로의 선택 필드 `portrait`는 규격에 맞는 Base64 문자열만 허용한다. 누락하면 사진 유지, 빈 문자열이면 삭제다. 사진과 소개는 V37의 같은 버전 비교와 트랜잭션을 사용하므로 오래된 수정 요청은 둘 다 반영하지 않는다. 사진이 없으면 응답에서 필드를 생략한다.

| 접근 | 공개 사진 표시 조건 |
| --- | --- |
| 본인 | 로그인한 매니저 본인, 계정 활성 및 기존 자격 심사 승인 |
| 예약 상세 | 배정된 환자 또는 예약 공유에 동의한 보호자. 예약과 진행 세션 담당자가 일치하고 동행이 끝나지 않았을 때 |
| 채팅 목록·상세 | 위의 조건과 채팅 접근 권한. 보호자는 예약·채팅 동의 모두 필요. 매니저가 보낸 메시지에만 담당자 사진 사용 |
| 기타 | 미배정·취소·동행 종료·담당자 변경·동의 철회·심사 불가 시 기본 표시 |

채팅은 `includePreview=true&includePortrait=true`일 때만 사진을 요청한다. 승인·활성 상태는 요청 내 담당자별로 확인하고, 외부 확인 후 배정·동의를 다시 조회한다. 앱은 현재 방 조회와 일치하지 않는 지연 응답을 무시한다. 기존 소개·채팅은 V41이 없을 때도 사진 없이 동작한다.

## 선택 자격

로그인한 매니저가 요양보호사·간병사·치매교육 세 항목을 각각 추가, 다시 선택, 삭제할 수 있다. 가상 이미지의 긴 변을 최대 192px로 줄이고 PNG로 다시 인코딩한다. 앱이 원본, 선택 URI, 촬영 메타데이터를 보관하거나 심사 API에 전송하지 않는다.

기기 초안은 백업 제외 영역에 Android Keystore의 AES-GCM 키와 사용자·자격별 인증 데이터로 보관한다. 로그아웃과 계정 교체 시 메모리를 해제하고, 같은 계정이 다시 로그인하면 불러온다. 앱 데이터 삭제·재설치·다른 기기로는 초안을 복원하지 않는다.

**검수 요청**을 별도로 확인한 경우에만 가상 도형의 128×128 축소본을 [V42 개발용 검수](preview-qualification-reviews.md)에 보낸다. 기기 사본 삭제와 서버 제출 철회는 별개다. 검토 중·등록 불가·검수 승인·철회 완료 상태는 서버에서 다시 조회한다. 서버 상태를 확인할 수 없으면 재시도만 가능하며, 초안을 자동 전송하거나 승인 상태를 임의로 표시하지 않는다.

실제 [자격 서류 등록](manager-qualification-preview.md)은 기존 정식 심사 1종만 허용한다. [V49 개발 배지](preview-qualification-reviews.md)는 공개에 동의한 제출본의 검수 승인으로 자격명만 표시한다. 필수 자격 승인·매칭 가능 여부·정식 서류 권한에는 영향이 없다.

## 검증 및 복구

- Android 단위 테스트: `ChatRoomDirectoryTest`에서 종료 방·구버전 응답의 기본 표시를 확인한다.
- 통합 개발 앱 계측: `ManagerPortraitPreviewTest`, `ManagerDocumentsFigmaTest`, `ManagerPublicProfileFigmaTest`, `CompanionChatFigmaTest`에서 합성 이미지 규격, 앱 메모리 초기화 후 복원, 계정 격리, 선택 서류 교체·삭제, 명시적 저장, 채팅 표시를 검사한다.
- Core API: `PreviewManagerApiIntegrationTests`와 `ChatPortraitsTest`에서 요청 형식·심사·채팅 동의 및 종료 경계를 검사한다. [SQL 검증](../../core-api/db/verification/preview_manager_portraits.sql)은 합성 계정과 픽셀로 접근 권한·버전·삭제를 확인하고 트랜잭션을 취소한다.
- [격리 DB 복구](../../core-api/db/rollback/V41__remove_preview_manager_portraits.sql)는 함수 두 개를 제거한다. 사진 테이블이 비어 있을 때만 삭제하고, 행이 있으면 직접 접근이 차단된 상태로 보존한다. Flyway 이력은 수정하지 않는다.
