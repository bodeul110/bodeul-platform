# 선택 자격 항목별 검수 (개발 전용)

- 작업 목적: 완성본 420~421·456~458의 선택 항목 세 개를 각각 제출·교체·삭제하고 실제 서버의 검토 대기·반려·승인 결과를 확인한다.
- 선택한 방식: 개발용 가상 자료만 V42의 별도 비공개 테이블에 두고, 앱은 본인 자료만 다룬다. 심사 권한은 기존 관리자 RBAC과 감사 기록으로 분리한다.
- 대안: 필수 자격 심사에 합치거나 단말에서 임의로 승인 처리하는 방식은 선택하지 않았다.
- 선택 이유: 매니저의 필수 심사·권한·프로필 사진과 선택 자격 검토를 분리한다. 자격명은 별도 동의와 해당 자료 승인이 모두 있어야 한다.
- 리스크: 픽셀 형식만으로 실문서나 개인정보를 판별할 수 없다. 실물 서류·개인정보·문자·얼굴이 들어간 사진은 사용하지 않는다. 검수용으로 만든 합성 도형만 사용하고 검증 후 항목을 삭제한다.

## 앱 계약

`preview & database & !production`에서 모의 결제·추가 입력·직접 매칭이 켜진 경우만 노출한다. `/api/appointments/manager-matches/qualifications`의 GET·POST는 Firebase 인증과 App Check를 요구하며, 활성 매니저가 필수 자격 심사 결과와 무관하게 자신의 선택 항목을 관리한다. 사용자 식별자는 요청에서 받지 않는다.

- GET은 `items` 목록, POST는 `kind`, `version`, `image`와 선택적인 `publishOnApproval`을 받고 같은 목록을 반환한다. 항목은 `kind`, `status`, `version`, `image`, `updatedAt`(UTC ISO 8601)으로 구성한다. 조회 결과를 캐시하지 않는다.
- 항목은 `CARE`, `PRIVATE`, `DEMENTIA`뿐이다. 처음에는 목록에 없으며 첫 제출의 버전은 0이다. `image`는 파일이 아닌 128×128 RGB565 픽셀 32,768바이트의 표준 Base64다. 메타데이터·원본·주소·이름·자유 입력란은 두지 않는다.
- 교체하면 다시 `PENDING`이다. 삭제는 빈 문자열을 전송해 픽셀을 없애고 `REMOVED`와 버전을 유지한다. 삭제 후에도 재등록은 마지막 버전으로만 가능하다. 같은 항목의 변경·심사마다 버전이 증가하며 409 응답 시 목록을 다시 읽는다.

## 승인 배지

V49는 해당 제출 건의 공개 선택만 보관한다. 생략·거절·기존 자료에는 동의를 추정하지 않는다. 승인된 자료가 남아 있고 현재 버전이 동의한 제출 버전의 바로 다음일 때에만 프로필 조회 권한 안에서 자격명을 보여 준다. 반려·철회·삭제·교체하면 표시하지 않는다. 새 증빙에는 동의와 검토가 다시 필요하다. 사진·서류·심사 사유는 프로필에 포함하지 않는다.

[프로필](manager-profile-and-match-filters.md)과 [검증 SQL](../../core-api/db/verification/preview_qualification_reviews.sql)은 V49까지 적용한 뒤 확인한다. 되돌릴 때는 먼저 서버를 이전 버전으로 전환한 뒤 [V49 롤백](../../core-api/db/rollback/V49__remove_preview_qualification_badges.sql)을 실행한다. 공개 선택이 초기화되며 V42 심사 원본은 삭제되지 않는다.

## 관리자 경계와 복구

웹 UI와 운영 심사는 변경하지 않는다. 개발용 관리자 서버 역할인 `bodeul_admin_runtime`만 현재 활성 `SUPER_ADMIN` 또는 `OPERATIONS`의 식별자로 다음 함수를 호출한다. 인증된 관리자의 식별자와 대상 매니저를 서버에서 확정해야 하며 클라이언트가 검토자를 지정할 수 없다.

1. `bodeul.inspect_preview_qualification(관리자 UUID, 매니저 UUID, 항목)`으로 대기 중인 항목 한 건만 확인한다.
2. 같은 관리자가 `bodeul.review_preview_qualification(관리자 UUID, 매니저 UUID, 항목, 확인한 버전, 결과, 사유 코드)`로 처리한다. 승인은 `APPROVED / CHECKED`, 반려는 `REJECTED / UNREADABLE` 또는 `REJECTED / WRONG_KIND`다. V20 감사에는 검수용 행 식별자와 상태·항목·버전·고정 사유만 남긴다.
3. 격리 DB에서 `core-api/db/verification/preview_qualification_reviews.sql`로 권한·상태 전이·감사를 확인한다. 롤백은 `core-api/db/rollback/V42__remove_preview_qualification_reviews.sql`로 접근 함수를 먼저 제거하고 빈 테이블만 삭제한다. 행이 있으면 비공개로 보존한다. 마이그레이션이 없거나 롤백된 경우 새 API만 503을 반환한다.

## 검증

격리 PGlite에서 V1, V20의 관리자 권한·감사 구간, V42를 순서대로 적용해 검증 SQL 전체를 통과했다. 빈 테이블 롤백 시 객체 제거, 합성 항목 한 건이 있는 경우 접근 함수 제거·직접 읽기 차단·재적용 후 항목 보존도 별도로 확인했다. 개발 DB 적용이나 실기기 확인을 대신하는 결과는 아니다.
