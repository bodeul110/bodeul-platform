# 환자 본인의 예약 추가 정보 (개발 검수)

- 작업 목적: [환자 정보](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-6389), [후견 안내](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-21554), [건강 상태와 사전 질문](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-6123)을 [배정 후 전달사항](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-15774)까지 연결한다.
- 선택한 방식: 통합 개발 빌드와 개발 서버에서 각각 추가로 켜는 합성 데이터 검수 경로다. 모의 결제 신규 예약에서만 사용하며 성년후견개시 여부는 화면 분기용으로만 쓰고 저장하거나 전송하지 않는다.
- 대안: 특이사항에 전화번호와 질문을 합치는 방식은 리포트 등 다른 화면에도 전달될 수 있고, 예약 뒤에 별도로 등록하면 저장 중 실패할 수 있어 제외했다.
- 선택 이유: 구버전 예약과 보호자 대리 신청을 그대로 유지하면서 예약 생성과 추가 정보 저장을 함께 처리한다. 사용자 프로필, 보호자 연락처, 매칭 공개 목록, 관리자 웹을 변경하지 않는다.
- 리스크: 실제 정보 수집, 보존, 위임과 열람 범위를 승인한 것이 아니다. 개발용 가상 입력만 사용한다. 운영 배포·이전 및 자동 수집은 하지 않는다.

## 계약

개발 프로젝트의 직접 매칭이 켜져 있어야 한다. [V36 마이그레이션](../../core-api/src/main/resources/db/migration/V36__appointment_care_details_preview.sql)으로 추가 정보 테이블을 분리한다. 직접 조회·쓰기는 허용하지 않고 전용 DB 함수만 Core API에서 사용한다. 권한 확인 실패 시 추가 정보 없이 기존 상세만 전달하며, 검수 기능을 끈 뒤 [롤백](../../core-api/db/rollback/V36__remove_appointment_care_details_preview.sql)은 저장된 정보가 없을 때만 가능하다.

- 앱은 `-PbodeulIntegratedPreview=true -PbodeulCareDetailsPreview=true`를 함께 사용한다. 서버는 개발 모의 결제와 `BODEUL_CARE_DETAILS_PREVIEW_ENABLED=true`가 필요하다. 기본값은 꺼짐이다.
- `POST /api/appointments/match-payment-preview/with-care-details`: 기존 모의 신청 값과 `careDetails`를 같이 전달한다. 구형 서버에서 값을 무시한 채 접수하지 않도록 기존 경로로 재전송하지 않는다.
- `GET /api/appointments/{id}?includeCareDetails=true`: 본인 환자 및 승인된 배정 매니저의 상세 조회에만 사용한다. 목록에는 포함하지 않고, 보호자와 배정 전·종료 후 매니저에게 공개하지 않는다.
- `PUT /api/appointments/{id}/care-details`: 본인 환자가 매칭 전 변경 가능한 버전에서만 기존 전달사항과 사전 질문·연락처를 함께 고친다. 신체 정보는 변경하지 않는다.
- `careDetails`는 성별(`sex`), 나이(`age`), 키(`heightCm`), 몸무게(`weightKg`), 사전 질문(`questions`), 위급상황 연락처(`emergencyPhone`)로 구성한다. 검수용 입력 범위는 1~120세, 30~250cm, 1~350kg, 질문 0~4개(각 1~100자), 0으로 시작하는 국내 번호 9~11자리다. 빈 질문은 등록하지 않는다.

## 검수 방법

1. 가상 환자로 신규 신청을 열고 환자 정보와 병원·시간을 입력한다. 후견개시 ‘예’에서 안내와 문의 진입을 확인한다. ‘아니요’에서만 계속할 수 있다.
2. 사전 질문을 추가·삭제하고 순서를 확인한다. 위급상황 연락처를 입력한다. 카드·계좌이체는 모의 매칭 경로로, 간편결제·현장결제는 별도 안내 후 추가 정보가 빠진 기존 경로로 진행한다.
3. 환자 상세에서 배정 전 질문과 연락처를 수정한다. 이전 버전의 수정 요청은 거부되고, 보호자와 매칭 후보에게 새 정보가 노출되지 않아야 한다.
4. 배정·모의 입금 완료 후 승인된 담당 매니저로 전달사항을 연다. 읽기 전용이며 계정 전환·종료 후에는 추가 정보를 다시 열 수 없어야 한다.
