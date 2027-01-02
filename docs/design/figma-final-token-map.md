# 완성본 스타일과 Android 리소스 대응표

2026-12-21, [보들 어플 완성본](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=0-1) 대표 화면 5개를 읽어 [#312](https://github.com/bodeul110/bodeul-platform/issues/312)의 구파일 가정을 다시 확인했다. **외부 스타일을 먼저 재사용한다.** 아래의 Android 이름은 앱 리소스다. Figma에 같은 이름의 변수를 등록했다는 뜻이 아니다.

## 무엇이 연결돼 있나

이 파일의 로컬 변수·컬렉션·페인트·텍스트·효과 스타일은 각각 0개로 조회됐다. 그러나 환자 홈의 [제목](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-6670)·[강조색](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-6671)·[그림자](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-6674)와 매니저 홈의 같은 세 예시는 실제 외부 라이브러리 스타일을 참조한다.

| 화면 | 노드 | 채우기 스타일 | 글자 스타일/텍스트 | 효과 스타일 | 변수 연결 | 좌우 15 | 간격 10/20 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| [환자·보호자 홈](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-6666) | 150 | 49 | 24/31 | 2 | 0 | 3 | 4/2 |
| [매니저 홈](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-7071) | 142 | 49 | 26/33 | 1 | 0 | 5 | 9/2 |
| [로그인](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-13671) | 139 | 14 | 6/38 | 0 | 65 | 4 | 1/0 |
| [이른 병원 예약 시각](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-1959) | 27 | 22 | 17/17 | 0 | 0 | 2 | 2/0 |
| [별점 선택](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-18690) | 63 | 18 | 10/10 | 0 | 0 | 6 | 5/4 |

- 앞쪽 수치는 프레임과 자손의 노드 수다. 숨은 레이어와 인스턴스 내부도 포함하므로 실제 화면에 보이는 개수나 서로 다른 스타일 수가 아니다. 로그인 변수 65개 노드는 모두 키보드 하위로, 컴포넌트 속성 33개와 채우기 32개다.
- 마지막 두 열은 키보드를 제외하고 자동 레이아웃에서 좌우 패딩이 모두 15인 곳과 항목 간격이 10 또는 20인 곳을 각각 센 값이다. 표본 5개에서는 간격 변수 연결이 없었다. 2·5·8·15·25·30 등 다른 간격도 있어 구파일의 4·8 단위로 일괄 반올림하지 않는다.

## 색상과 효과

[공통 값](../../app/src/main/res/values/tokens_figma_final.xml)과 [공통 스타일](../../app/src/main/res/values/styles_figma_final.xml)을 우선 사용한다.

| 완성본 이름 | 관찰값 | Android 이름과 용도 |
| --- | --- | --- |
| Main Blue | `#01A1FF` | `final_brand_primary` 기본 버튼 배경 |
| Main Blue (Text) | `#018DFF` | 디자인 강조색. 앱 필수 글자는 `final_text_accent_accessible` (`#006BBD`)로 구분 |
| White / Gray 1 (BG) | `#FFFFFF` / `#F2F5F8` | `final_surface` 바탕 / `final_input_surface` 입력 배경 |
| Gray 2 (Line) | `#EDF1F7` | `final_line` 구분선 |
| Black / Gray 8 | `#000000` / `#545B68` | `final_text_primary` 본문 / `final_text_secondary` 보조 문구 |
| Gray 6 | `#94A3B8` | 필수 입력 힌트에는 그대로 쓰지 않는다. `final_text_hint`는 Gray 8, `final_text_on_primary`는 Black이다. [#510](https://github.com/bodeul110/bodeul-platform/pull/510)의 대비 조정이다. |
| Main Box Dropshadow | `#8FAFC34D` (RGBA), x 0·y 3·흐림 20·확장 0 | 외부 효과 스타일. Android 공통 토큰에 1:1 대응값이 없으며 RGBA를 Android ARGB로 그대로 복사하지 않는다. |

## 글자와 치수

키보드를 제외한 표본의 제품 문구는 Pretendard였다. SF Pro 예외 3개는 두 홈과 로그인 상단의 상태 표시줄 시계다. Android는 시스템 표시줄과 키보드를 사용한다.

| 완성본 | Android |
| --- | --- |
| Large Title 2 · 22B, 줄 높이 28 | [고객 홈](../../app/src/main/res/layout/activity_client_home_figma.xml)·[매니저 홈](../../app/src/main/res/layout/activity_manager_home.xml) 제목의 22sp/28sp. 별도의 공통 제목 토큰은 아님 |
| Body 3 · 14M, 줄 높이 20 | `TextAppearance.BodeulFinal.Body` · `final_body_size` / `final_body_line_height` |
| Header 3 · 15B, 줄 높이 22 | `TextAppearance.BodeulFinal.Button` · `final_button_size` / `final_button_line_height` |
| Caption 1 · 13M, 줄 높이 18 | `TextAppearance.BodeulFinal.Caption` · `final_caption_size` / `final_caption_line_height` |
| 좌우 여백 15 · 컨트롤 간격 10 · 구역 간격 20 | `final_screen_gutter` · `final_control_gap` · `final_section_gap` (dp) |
| [로그인 입력](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-13672) 50 · [버튼](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-13674) 56 · 모서리 10 | `final_input_height` · `final_button_height` · `final_corner_control` (dp). `final_touch_target` 48dp는 앱의 터치 기준이다. |

## 추가 화면의 공통 값

2027-01-02에 예약, 진행·리포트, 가입·설정과 알림 등 완성본 23개 프레임의 스타일을 대조했다. 예: [예약](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-6506), [측정](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-18571), [최종 리포트](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-17032). 기존 앱에서 같은 값이 반복된 항목만 참조로 바꿨다. 화면별 굵기·색 대비와 여백 예외는 유지한다.

| 스타일 | 앱 공통 값 |
| --- | --- |
| Right Blue · `#E7F5FF` | `final_selected_surface`를 예약 선택·매칭 필터·동행 강조·문의 답변이 함께 참조 |
| Large Title 1 · 25B / 32 | `final_large_title_size` / `final_large_title_line_height` |
| Large Title 3 · 20B / 26, Title · 18 / 26 | `final_page_title_size`, `final_section_title_size` / `final_title_line_height` |
| Header · 16 | `final_header_size` |
| 손으로 누르는 최소 영역 | 채팅·프로필·설정·문의의 기존 48dp를 `final_touch_target`으로 통일 |

## 다음 편집에서 확인할 것

1. 디자인팀이 공유 라이브러리의 원본과 편집 범위를 확인한다. 별도 컬렉션을 복제하거나 기존 스타일 연결을 해제하지 않는다.
2. 원시값과 역할을 구분한다. 예를 들어 버튼 배경과 작은 강조 문구에 같은 파란색을 강제하지 않는다. 오류·비활성 등 이번 표본에서 확인하지 않은 상태는 해당 컴포넌트에서 확인한다.
3. 시험 화면에서 좌우 여백과 간격을 먼저 연결한 후 기존 화면과 나란히 비교한다. 이름, 노드, 변경 전후 캡처와 남은 예외를 이슈에 남긴다. 이 문서를 위해 원본을 편집하지 않았다.
