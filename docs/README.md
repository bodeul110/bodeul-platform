# 문서 홈

기능·화면 기준 갱신: 2026-12-09

이 문서는 현재 저장소 문서의 단일 진입점이다. `docs/` 루트에는 이 색인만 두고 실제 문서는 주제별 하위 디렉터리에 둔다.

## 먼저 확인할 기준

1. [기획·디자인·구현 기준](planning/source-of-truth.md)
2. [완성본 기능 목표와 현재 앱: 원본 화면·구현 차이·다음 순서](planning/screen-restructure-target.md)
3. [현재 구현 상태와 검증 기록](status/implementation-status.md)
4. [정책 답변과 9월 MVP 대조 기록](planning/notion-product-alignment.md)
5. [목표 인프라 구조](architecture/target-infrastructure.md)

기능·화면·사용자 흐름은 [Figma 보들 어플 완성본](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=0-1)이 기준이다. Notion은 원본에 없는 세부 동작과 확정 정책을 보완한다. 현재 가능한 동작은 코드·검증 기록으로, 서버 계약은 코드·migration으로 확인한다.

## 작업별 진입점

| 작업 | 먼저 볼 문서 |
| --- | --- |
| 기능 추가·범위 판단 | [완성본과 구현 차이](planning/screen-restructure-target.md), [기준이 충돌할 때](planning/source-of-truth.md), [가역적인 정책 기본값](planning/mvp-policy-default-boundary.md) |
| Android 화면 수정 | [완성본 원본 화면과 반영 순서](planning/screen-restructure-target.md), [화면별 구현 기록](design/README.md) |
| API·DB 변경 | [Core API](../core-api/README.md), [예약 계약](architecture/appointment-core-api.md), [동행 계약](architecture/companion-session-core-api.md), [DB migration 목록](architecture/database-migration-catalog.md) |
| 인프라·배포 | [인프라 개요](architecture/infrastructure.md), [개발·운영 환경 기준](operations/dev-production-branch-transition-plan.md), [Production 인프라 기본값](operations/production-infrastructure-defaults.md) |
| Firebase 운영 | [Firebase 설정](operations/firebase/setup.md), [운영 문서](operations/README.md) |
| 보안·권한 | [보안 문서](security/README.md), [데이터 보관 및 파기 정책](operations/data-retention-policy.md) |
| 소유 계정·개발 접근 | [서비스 소유 계정과 개발 권한](operations/service-ownership-and-access.md), [Google Cloud IAM 기준](operations/google-cloud-access-governance.md) |
| 기획·법률 정책 확인 | [Notion 제품 기준 정합성](planning/notion-product-alignment.md), [MVP 임시 정책값 결정 경계](planning/mvp-policy-default-boundary.md), [2026-08-25 정책·법률 점검](reports/notion-policy-legal-alignment-2026-08-25.md) |
| 검증 결과 확인 | [현재 구현 상태](status/implementation-status.md), [보고서](reports/README.md) |

## 카테고리

| 디렉터리 | 용도 |
| --- | --- |
| [status](status/README.md) | 현재 구현 상태와 변경 이력 |
| [planning](planning/README.md) | 제품 기준, MVP 범위, 화면 구조와 미결 정책 |
| [architecture](architecture/README.md) | 시스템 구조, 인프라, 데이터·API 계약 |
| [operations](operations/README.md) | 협업, 내부 테스트, QA, Firebase와 운영 절차 |
| [security](security/README.md) | 권한, 보안 규칙, 암호화 판단과 토큰 정책 |
| [design](design/README.md) | Figma 현행 화면 지도와 과거 디자인 감사 |
| [features](features/README.md) | 기능별 구현 메모 |
| [reports](reports/README.md) | 날짜별 점검과 실행 결과 |
| [local](local/README.md) | Git에 올리지 않는 과거 원본·로컬 참조 자료 |
| [archive](archive/README.md) | 구버전·보조 문서 |

## 외부 자료 원칙

- Notion에서 승인된 운영 정책과 Figma에 없는 요구를 확인한다. 비공개 URL, 페이지 ID, 계정 정보와 개인정보는 공개 저장소에 기록하지 않는다.
- 답변이 작성됐더라도 확정자·확정일이 없거나 다른 정책 문서와 충돌하면 최종 승인으로 보지 않는다.
- `보들 어플 완성본`의 `Page 1`이 현재 원본이다. `보들 MVP`와 `보들 가이드`는 서로 다른 과거 파일이다. 같은 페이지 번호만으로 원본을 식별하지 않는다.
- `docs/local/`의 기능설명서 PDF와 `design_refs/local/`의 export는 과거 또는 임시 스냅샷이다.
- Figma나 Notion의 `구현 완료` 표기는 코드와 검증 기록 없이 현재 구현 근거로 쓰지 않는다.

## 정리 기준

- 새 설계 판단은 주제별 기준 문서에 반영하고 날짜별 실행 결과는 `reports/`에 둔다.
- 과거 판단을 설명하는 문서는 삭제하지 않고 `당시 감사 이력`으로 표시한다.
- 기능·보안·인프라 변경이 들어가면 관련 계약과 `status/implementation-status.md`를 같은 작업에서 갱신한다.
- 링크가 없는 비공개 자료는 제목과 역할만 적고 팀 워크스페이스에서 검색한다.
- `구현`, `당시 검증`, `현재 운영 가능`을 구분한다. PR 병합과 과거 성공 기록만으로 서버·DB의 현재 가용성을 보장하지 않는다.
- 날짜가 붙은 보고서와 누적 이력은 당시 결과를 보존한다. [9월 문서 점검](reports/document-refresh-2026-09-27.md)은 당시 범위이며 현재 기능 목표는 위의 완성본을 따른다.
