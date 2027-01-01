# 역할별 홈 바로가기와 서류 상태

- 작업 목적: [환자·보호자 홈](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-6666)의 예약 카드와 [매니저 홈](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-7071)의 매칭 현황을 완성본의 탭 동작에 맞춘다.
- 선택한 방식: 기존 예약 양식의 위치 진입 경로와 본인 매칭 내역 필터를 재사용하고 매니저 홈에 서류 화면과 같은 파일·검토 상태 판정을 적용한다.
- 대안: 홈에 별도 검색창과 매칭 목록을 만들거나 서류 상태 코드만 비교할 수 있다.
- 선택 이유: 현재 데이터 계약에서는 예약 작성 권한과 매칭 조회 범위를 화면마다 따로 계산할 이유가 없다. 상태 코드만 보면 파일이 없거나 교체가 필요한 계정에도 등록 완료처럼 보일 수 있다.
- 리스크: 홈 집계는 조회된 최대 100건 기준이다. 심사 소요 기간은 시안의 예상치이며 자동 승인 기한이 아니다. 현재 계약의 유효한 자격 증빙 판정을 여러 서류의 개별 승인으로 해석하지 않는다.

| 화면 | 동작 |
|---|---|
| 환자·보호자 예약 카드 | 제목과 여백을 누르면 기존 [동행 위치](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-1117) 진입을 요청한다. 환자는 병원 선택 상태에 따라 병원 또는 만남 장소를 선택하고, 보호자는 기존 역할 확인과 대리 예약 절차를 거친다. 날짜·시간, 초기화, 계속하기는 각 버튼 동작을 유지한다. |
| 매칭 현황 | 머리글·진행중·완료·취소를 누르면 해당 필터로 매칭내역을 연다. 머리글의 초기 필터는 진행중이다. 캘린더 필터와 별도로 보존한다. |
| [가입 심사 중](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-7233) | 유효한 파일이 검토 대기 상태일 때 심사 안내를 표시한다. 매칭 현황과 추가 서류 카드는 숨기며 하단 탭과 실제 배정된 동행의 진입 경로는 바꾸지 않는다. |
| [등록 완료](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-7155) | 유효한 파일이 승인된 경우 등록 카드를 숨긴다. 마이의 서류 관리는 유지한다. 보완 요청, 초안, 파일 누락·교체는 등록 카드를 표시한다. |

검증 대상은 [고객 홈 테스트](../../app/src/androidTestDebug/java/com/example/bodeul/debug/ClientHomeFigmaPreviewTest.java)와 [매니저 홈 테스트](../../app/src/androidTestDebug/java/com/example/bodeul/debug/ManagerHomeFigmaPreviewTest.java)다. 두 테스트는 합성 데이터로 이동 대상, 필터, 화면 재생성, 승인 상태와 실제 파일의 불일치를 검사한다. 실제 예약 생성이나 서류 심사 성공의 증적은 아니다.
