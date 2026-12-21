# 완료 예약의 항목별 별점

- 작업 목적: [완성본](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-18646)의 친절도·전문성·소통 만족도를 환자가 각각 고르고 저장한 그대로 다시 확인한다.
- 선택한 방식: 완료된 본인 예약의 후속 기록에 1~5점 세 개를 한 묶음으로 저장한다. 서버가 내려준 후속 기록 버전을 함께 보낸다.
- 대안: 기존 종합 평가 코드를 세 점수로 복제하거나 평균으로 다시 변환할 수 있다.
- 선택 이유: 이전 평가에는 세부 항목별 근거가 없다. 종합 평가와 정산·문의 상태를 그대로 보존하면서 같은 예약의 동시 수정도 구분한다.
- 리스크: 이전 서버는 새 전용 경로를 알지 못한다. DB에 세 칸이 없는 동안 새 기록은 저장하지 않고 종전 기록은 계속 읽는다. 매니저별 공개·집계와 평가에 따른 제재는 포함하지 않는다.

## 읽기와 저장

1. 이용 내역의 ‘별점 남기기’ 또는 완료 상세에서 같은 입력 창을 연다. 매니저 정보는 본인 예약 상세에서 조회한 내용만 사용한다. 확인되지 않은 온도·경력·자격은 표시하지 않는다.
2. [예약 API](../architecture/appointment-core-api.md)의 후속 기록을 읽는다. `reviewStars`가 없으면 세 항목은 미선택이다. 조회에 실패하면 다시 불러오도록 안내한다.
3. `PUT /api/appointments/{id}/follow-up/stars`에는 다음처럼 조회 당시의 후속 기록 버전과 정수 세 개를 보낸다. 예약 자체의 버전이 아니다.

```json
{ "version": 2, "kindness": 4, "professionalism": 5, "communication": 2 }
```

4. 세 값 중 하나라도 빠지거나 범위를 벗어나면 400, 환자가 아니거나 다른 환자의 예약이면 403, 완료 전이거나 버전이 다르면 409다. 재조회한 버전으로 몰래 덮어쓰지 않는다.
5. 성공 시 응답의 예약 ID·증가한 버전·세 점수를 대조한다. `reviewRatingCode`와 `reviewSavedAt`은 과거 종합 평가에만 해당한다. 담당 매니저와 보호자에게는 후속 기록을 볼 수 있는 경우에도 세부 점수를 보내지 않는다. 화면을 닫았다가 열면 저장한 별점만 복원한다. 화면 회전 때 작성 중인 값은 같은 환자·예약·버전에서만 유지한다.

## 배포와 검증

- [V31](../../core-api/src/main/resources/db/migration/V31__add_follow_up_review_stars.sql)은 기존 표에 세 열과 일괄 입력 제약을 추가한다. Core 실행 역할만 세 열의 추가·수정 권한을 받는다. 관리자 웹은 별도 변경이 필요 없고 기존 정산 처리와 종합 후기는 유지한다. 추가적인 공개 후기·집계 API는 없다.
- V31 적용 전에는 기존 조회와 정산은 가능하되 새 별점 저장은 503이다. 이전 서버에는 별점 전용 경로가 없어 저장 성공으로 오인하지 않는다. 원격 적용 전에 배포 경로와 백업을 확인하고, 대응 앱을 배포하기 전에 개발 환경에서 저장·재조회를 확인한다.
- [격리 PostgreSQL 검사](../../core-api/src/test/java/com/bodeul/core/appointment/GuardianBookingTransactionPostgresTests.java)는 최초 저장·수정·충돌, 잘못된 세트, 기존 스키마 호환, [롤백](../../core-api/db/rollback/V31__remove_follow_up_review_stars.sql) 거부와 빈 상태 복구를 확인한다. [에뮬레이터 검사](../../app/src/androidTestDebug/java/com/example/bodeul/debug/BookingStatusFigmaTest.java)는 합성 예약으로 동작하며 원격 데이터 저장 증거와 구분한다.
