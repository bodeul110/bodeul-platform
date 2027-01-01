# 신청 단계의 거동·직접 매칭 조건

- 작업 목적: [완성본의 거동 상태 안내](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-21540)대로 새 신청에서 휠체어·와상 동행을 지원 대상으로 오해하거나, 매니저에게 노출되지 않는 모의 결제 신청을 피한다.
- 선택한 방식: 환자·보호자 화면에서 휠체어·와상을 선택하면 안내와 문의 경로를 보여 주며 다른 상태로 자동 대체하지 않는다. 보호자 신규 요청과 환자 모의 결제 신청은 서버에서도 거른다. 직접 매칭 카드·무통장입금 신청에서는 무관·여성·남성을 선택할 수 있다. 신규 신청이나 희망 성별 변경 시 서버가 해당 조건에 맞는 매니저 등록 여부를 확인하며, 병원명·진료과명, 단계 계약 1, 비어 있지 않은 단계 목록도 저장 직전에 확인한다.
- 대안: 희망 성별을 자동으로 무관으로 바꾸거나 다른 진료과 가이드를 대체 적용하는 방식은 선택하지 않는다.
- 선택 이유: 기존 매니저 자격 확인, 모의 결제, 관리자 배정 계약과 고정 요금은 바꾸지 않으면서 사용자가 직접 조건을 다시 선택할 수 있다.
- 리스크: 병원·진료과 일치 여부는 최종 신청 시 확인하며, 이후 가이드 변경이나 매니저 부족까지 보장하지 않는다. 일반 예약 API와 관리자 배정은 하위 호환을 위해 그대로 둔다. 신규 제한은 기존 예약 조회·동일 요청 재시도에 소급하지 않으며, 모의 예약 수정 시에는 실제로 바뀐 조건을 검사한다.

## 검증 범위

Android `BookingLifecycleTest`, `GuardianBookingInboxCoordinatorTest`, `BookingHospitalFigmaTest`에서 [이전 환자 정보 선택](booking-participant-reuse.md)과 희망 성별 전달을, `BookingFigmaPreviewTest`에서 거동 안내 후 재선택을 확인한다. Core API `DefaultAppointmentServiceTests`와 격리 PostgreSQL `GuardianBookingTransactionPostgresTests.PreviewPayment`에서는 지원하지 않는 신규 신청 거절 및 기존 요청의 중복 저장 방지를 확인한다. 성별 지정 직접 매칭은 V40이 필요하며 기존 관리자 배정은 변경하지 않는다.
