# 환자 예약 취소 확인

- 작업 목적: 피그마의 매칭 취소와 배정 후 동행 취소를 구별하고, 확인 중 다른 사람이 변경한 예약은 그대로 두도록 한다.
- 선택한 방식: 화면에서 확인한 예약 ID·상태·버전·계정을 고정한다. 매칭·입금 대기와 배정 후 진행 전 모두 사유를 선택하고 상태별로 다른 문구로 최종 확인한다.
- 대안: 전송 직전 서버에서 최신 버전을 받아 무조건 취소하거나 사유를 기존 주의사항에 합친다.
- 선택 이유: 첫 방식은 매칭 직후 바뀐 조건을 보지 않은 채 취소할 수 있다. 두 번째 방식은 환자의 기존 전달사항을 훼손하고 의도하지 않은 상대방에게 건강 관련 입력을 노출한다.
- 리스크: 선택 중 배정·입금·계정이 바뀔 수 있다. 선택창을 닫고 변경을 안내한 뒤 다시 불러온다. 요청 후에는 서버의 기존 버전·참여자·세션 검사가 최종 기준이다.

## 완성본과의 경계

- [매칭 중](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-17162)과 [입금 대기](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-17255)는 [매칭 취소](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-17111)로 연결한다. 단순 닫기와 취소 실행을 구분한다.
- [진행 전](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-17352)은 [사유 선택](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-17761)과 [기타 입력](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-17805)을 거친다. 최종 확인 시에만 서버에 사유를 전송한다. 기타 메모는 100자 이내이며 로그와 화면 저장 상태에는 넣지 않는다.
- 예약 자체는 환자 본인만 취소한다. [만남 2일 전 화면](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-17451)의 버튼 차이만으로 환불 금액·시점을 정하지 않는다. [매니저 배정 취소와 재매칭](booking-cancellation-rematch.md)은 별도 경로다.

## 기존 취소 절차 확인 (V38 이전)

- 앱 단위 테스트와 일반·글자 200%(320dp) 환경에서 예약 버전 변경, 중복 확인, 사유 선택, 100자 입력, 화면 이탈과 상태 변경 시 입력 폐기를 확인했다.
- 개발 Preview와 Galaxy S24에서 별도 매칭 대기 예약을 이용했다. 유지하기 후 예약과 버전이 그대로였고, 전달사항이 바뀐 뒤 이전 버전으로 보낸 취소는 거절됐다. 최신 상세에서 취소 후 화면을 다시 만들고 서버에서도 취소 상태를 확인했다. 실제 결제·환불과 배정된 실사용 예약 취소는 하지 않았다.
