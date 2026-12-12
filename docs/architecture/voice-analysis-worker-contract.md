# 진료 녹음 리포트 초안: 매니저와 분석 작업기 API

[개발용 음성 분석](../design/consultation-voice-preview.md)의 API 계약이다. 기본값은 비활성이고 실제 진료·개인정보가 없는 테스트 음성만 대상으로 한다.
초안은 확정 리포트(`session_reports`)와 따로 둔다. 매니저가 확인해 기존 리포트 API로 저장한 것만 확정 리포트가 된다.

- 서버 코드: `core-api/src/main/java/com/bodeul/core/voice/`, `auth/VoiceWorkerAuthenticationFilter.java`
- 표: `bodeul.voice_report_drafts` (V28)
- 분석 작업기는 이 저장소 밖에 있는 별도 프로그램이다. 이 문서의 3절이 그 프로그램과의 약속이다.

## 1. 흐름

```
매니저 앱                 보들 서버                    녹음 저장소            분석 작업기
   │ ① 초안 만들기 ─────────▶│  (UPLOADING)
   │◀──── 올릴 주소 ─────────│
   │ ② 녹음 PUT ──────────────────────────────────────▶│
   │ ③ 다 올렸음 ───────────▶│  (QUEUED)
   │                          │◀──────────── ④ 일감 있나요? (10초마다) ──────────│
   │                          │───────────── 일감 + 녹음 받을 주소 ─────────────▶│ (PROCESSING)
   │                          │                           │◀──── 녹음 내려받기 ───│
   │                          │◀──────────── ⑤ 결과 올리기 ───────────────────────│ (READY)
   │ ⑥ 초안 보기 ───────────▶│
   │ ⑦ 확인 또는 버리기 ────▶│  (CONFIRMED / DISCARDED, 원문 파기)
```

- 오디오 파일은 Core API를 지나지 않는다. 대화록과 분석 결과는 Core API가 받는다. 앱과 작업기가 저장소와 직접 주고받고, 서버는 수명이 짧은 서명 주소만 만든다.
- 작업기와의 연결은 전부 작업기에서 서버 쪽으로 나간다. 작업기가 있는 곳의 방화벽을 열 필요가 없다.

## 2. 매니저 API

주소 앞부분은 `/api/companion-sessions/{sessionId}/voice-report-drafts` 이고 Firebase ID 토큰과 App Check 토큰이 모두 필요하다. 다른 API의 App Check 관찰 모드와는 별개다.
**해당 동행에 배정된 매니저 본인**의 요청만 처리한다. 취소된 동행이나 다른 담당자가 만든 초안에는 접근할 수 없다. 새 녹음 생성과 대기열 등록은 실제 `CONSULTATION_SUPPORT` 단계에서만 가능하다. 리포트 제출이 끝나면 목록·상세 조회를 차단한다.

| 요청 | 하는 일 |
| --- | --- |
| `POST` (본문 아래) | 초안을 만들고 녹음을 올릴 주소를 준다. 같은 `clientRequestId` 로 다시 부르면 같은 초안이 온다 |
| `GET` | 이 동행의 최근 초안 10건. 초안 내용과 대화록은 없다 |
| `GET /{draftId}` | 초안 하나. `READY` 일 때만 `reportDraft`, `reportSummary`, `speakerReviewNeeded`, `transcript` 가 있다 |
| `POST /{draftId}/queue` | 녹음을 다 올렸다고 알린다. 저장소 파일 크기가 선언값과 같아야 한다 |
| `POST /{draftId}/confirm` | 기존 리포트 저장 성공(`report_generation_status=READY`) 후에만 초안을 확정하고 원문을 비운다 |
| `POST /{draftId}/discard` | 열려 있는 초안을 버린다. 결과 원문을 비우고 녹음 삭제를 요청한다 |

초안 만들기 요청과 응답:

```json
{"clientRequestId": "9b047d55-…", "contentType": "audio/mp4", "sizeBytes": 1048576, "speakers": 2, "consultDate": "2026-12-08"}
```

```json
{
  "draft": {"id": "0d9f6c0e-…", "companionSessionId": "ae9bcf19-…", "status": "UPLOADING",
            "errorCode": null, "createdAt": "…", "expiresAt": "…",
            "reportDraft": null, "reportSummary": null, "speakerReviewNeeded": null, "transcript": null},
  "upload": {"url": "https://storage.googleapis.com/…", "method": "PUT",
             "headers": {"Content-Type": "audio/mp4", "x-goog-content-length-range": "1,1048576", "x-goog-if-generation-match": "0"},
             "expiresAt": "…"}
}
```

- `speakers`(1~6), `consultDate` 는 생략할 수 있다. 날짜를 비우면 한국 시간의 오늘로 본다. 진료과는 예약에 적힌 것을 서버가 넣는다.
- 받는 형식: `audio/mp4`, `audio/x-m4a`, `audio/aac`, `audio/mpeg`, `audio/wav`, `audio/x-wav`, `audio/ogg`, `audio/webm`, `audio/3gpp`, `audio/amr`. 크기는 200MB 까지.
- **앱은 `upload.headers` 를 그대로 붙여 `upload.url` 로 PUT 한다.** 헤더가 하나라도 다르면 저장소가 받지 않는다.
  형식·크기 한도·덮어쓰기 금지가 서명에 묶여 있다. 올리기 주소는 15분 뒤 못 쓴다. 지났으면 같은 `clientRequestId` 로 다시 만들면 새 주소가 온다.
- `status`: `UPLOADING` → `QUEUED` → `PROCESSING` → `READY` → `CONFIRMED`. 그 밖에 `FAILED`, `DISCARDED`, 보관 기한이 지난 `EXPIRED`.
- `reportDraft` 의 칸 이름은 리포트 저장 요청(`PUT …/report`)과 같다: `summary`, `treatmentNotes`, `medicationNotes`, `medicationName`,
  `medicationChangeSummary`, `medicationScheduleNote`, `nextVisitAt`, 그리고 근거 문장인 `nextVisitNote`.
  `summary` 는 항상 비어 있다(요약은 매니저가 쓴다). 글 칸은 의사가 한 말을 그대로 옮긴 것이고 앞의 `[분:초]` 는 녹음에서의 자리다.
- `reportSummary` 는 초안을 "앞말 - 뒷말" 낱말로 줄인 요약본이다. 앱은 항목별로 요약을 보여 주고, 펼치면 시각과 근거 문장을 표시한다.
  항목은 `{kind, label, value, atMs, quote, date}` 이다. 예: `{kind: "duration", label: "약", value: "5일", atMs: 36000, quote: "약은 5일 치 드릴게요.", date: null}`.
  - `kind`: `diagnosis`(진단), `normal`(이상 없음), `test`(검사 수치), `medication`(약), `change`(약 바뀜), `how`(복용법),
    `duration`(처방 기간), `caution`(주의), `lifestyle`(생활 지도), `homework`(해 올 일), `next_visit`(다음 진료). 이 순서로 온다.
  - `value` 안의 ` · ` 는 낱말을 나눈 자리다(`하루 1번 · 아침 · 식후`). `date` 는 다음 진료 날짜를 말했을 때만 있다.
  - `quote` 와 `atMs` 는 근거 문장과 녹음 속 자리다. 앱에서 원문을 확인할 때 사용한다.
  - 요약본은 초안을 대신하지 않는다. 못 읽은 말은 빠져 있고, 받아 적기가 틀리면 틀린 낱말이 그대로 나온다.
  - 서버는 최대 100항목까지 싣는다.
- `speakerReviewNeeded` 가 true 면 누가 말했는지 가려내기 어려웠던 녹음이다. 화면에서 더 꼼꼼히 보라고 알린다.
  의사를 못 찾았거나, 화자분리가 실패해 분석이 문장마다 역할을 다시 가른 녹음(`operations.counts` 의
  `doctor_not_found`, `diarization_collapsed`)이 여기에 든다.
- `transcript` 는 `{startMs, role, text}` 의 목록이다. 매니저가 초안의 근거를 확인하는 용도다.

| 응답 | `error` | 뜻 |
| --- | --- | --- |
| `400` | `invalid_voice_report_draft_request` | 요청 모양·형식·크기가 틀리다 |
| `403` | `voice_report_draft_manager_required`, `voice_report_draft_permission_denied` | 매니저가 아니거나 배정된 매니저가 아니다 |
| `404` | `voice_report_draft_session_not_found`, `voice_report_draft_not_found` | |
| `409` | `voice_report_draft_state_conflict` | 지금 상태에서 할 수 없다(취소된 동행, 준비 안 된 초안의 확인 등) |
| `409` | `voice_recording_not_uploaded` | 저장소에 녹음이 없는데 다 올렸다고 알렸다 |
| `429` | `voice_report_draft_limit_exceeded` | 같은 동행에서 최근 24시간 동안 이미 초안 10건을 만들었다. 같은 요청 번호의 재시도는 허용한다 |
| `503` | `voice_recording_storage_unavailable`, `voice_report_draft_database_failure` | 잠시 뒤 다시 |

## 3. 분석 작업기 창구

주소 앞부분은 `/api/internal/voice-analysis/jobs` 이다.

- 모든 요청에 `Authorization: Bearer <작업기 열쇠>` 가 붙는다. 열쇠는 32자 이상이고 `BODEUL_VOICE_WORKER_KEY` 로 넣는다.
  기능을 켠 Preview에서는 열쇠가 없거나 짧으면 서버 기동을 거부한다. 필터도 미설정 요청을 거절한다.
- 이 경로에는 작업기 열쇠만 통한다. 사용자 토큰으로는 들어오지 못하고, 작업기 열쇠는 이 경로 밖에서 아무 권한도 없다.
  App Check 도 이 경로에는 걸지 않는다.
- 본문은 JSON, UTF-8, 칸 이름은 snake_case 다.

| 응답 | 뜻 |
| --- | --- |
| `401 invalid_worker_key` | 열쇠가 없거나 틀리다 |
| `404 voice_analysis_job_not_found` | 그런 일감이 없다 |
| `409 voice_analysis_job_not_owned` | 그 일감은 더 이상 이 작업기의 것이 아니다(기한 지남, 번호 다름, 이미 끝남, 매니저가 버림) |
| `422 invalid_voice_analysis_request` | 본문의 모양이 틀리다 |
| `503` | 잠시 뒤 다시 |

### 일감 가져가기

`POST /claim` `{"worker_id": "macmini-1"}` → 일감이 없으면 `204`, 있으면 `200`:

```json
{"job_id": "0d9f6c0e-…", "attempt": 1, "audio_url": "https://storage.googleapis.com/…?X-Goog-Signature=…",
 "department": "내과", "speakers": 2, "consult_date": "2026-12-08", "questions": null}
```

- 오래 기다린 일감부터 준다. 한 일감을 두 작업기에 동시에 주지 않는다(`for update skip locked`).
- 줄 때마다 `attempt` 를 1 올리고 기한(기본 60분)을 건다. 기한 안에 결과도 실패도 없으면 다시 대기로 돌린다.
  3번을 넘기면 `FAILED`(`lease_expired`)로 끝낸다.
- `audio_url` 은 줄 때마다 새로 만드는 10분짜리 서명 주소다.
- `department`, `speakers`, `consult_date` 는 없을 수 있다. `questions` 는 지금은 항상 null 이다.

### 결과 올리기, 실패 알리기

- `POST /{job_id}/result` `{"attempt": 1, "result": {…}}` → `204`.
  `result` 에는 객체 `report_draft`, `meta` 와 배열 `speakers`, `transcript` 가 있어야 한다. 받으면 초안은 `READY` 가 되고 녹음을 지운다.
- `POST /{job_id}/failure` `{"attempt": 1, "code": "no_speech", "message": "…", "retryable": false}` → `204`.
  `retryable` 이 true 이고 횟수가 남았으면 다시 대기로, 아니면 `FAILED` 로 끝내고 녹음을 지운다. `code` 는 초안의 `errorCode` 로 매니저 API 에 나간다.
- 두 요청 모두 현재 `attempt`와 처리 기한을 검증한다. 결과 저장 시에는 요청자가 계속 담당자인지, 동행이 취소·완료되지 않았는지도 다시 확인한다.

## 4. 보관과 파기

- 초안(대화록 포함)의 **조회 가능 기간은 생성 후 최대 24시간**이다. 물리적 삭제 시각을 보장하는 값은 아니다.
- 결과 원문(`result`)은 `READY` 인 동안에만 있다. 매니저가 확인하거나 버리면 그 자리에서, 기한이 지나면 작업기가 다음 일감을 요청할 때 비운다. 작업기 중단 중에는 별도 파기 점검이 필요하다.
  기한이 지난 초안은 비우기 전이라도 API 가 내용을 내주지 않는다.
- 결과 수신·최종 실패 응답·확정·폐기 시 녹음 삭제를 요청한다. 응답 없이 처리 기한을 넘기거나 삭제가 실패한 파일은 비공개 버킷의 수명 주기 규칙으로 정리한다.
- 서버 로그에는 초안·동행 식별자, 시도 번호와 결과 코드 등 처리 메타데이터를 남긴다. 대화 내용과 서명 주소는 남기지 않는다.
- `bodeul_core_runtime` 만 이 표를 읽고 쓴다(지우기 권한 없음). Data API·관리자 웹·파기 작업 계정에는 권한이 없다.

## 5. 설정

| 환경 변수 | 기본 | 설명 |
| --- | --- | --- |
| `BODEUL_VOICE_ANALYSIS_ENABLED` | `false` | `preview`에서만 활성화할 수 있다. `production`은 제외한다 |
| `BODEUL_VOICE_WORKER_KEY` | 없음 | 작업기 열쇠. 32자 이상. 활성화 시 필수 |
| `BODEUL_VOICE_RECORDING_BUCKET` | 없음 | 녹음을 두는 버킷. 활성화 시 `bodeul-dev-voice-`로 시작하는 개발 전용 버킷 필수 |
| `BODEUL_VOICE_LEASE` | `60m` | 일감을 내준 뒤 기다리는 시간. 가장 긴 녹음이 끝나고도 남아야 한다 |
| `BODEUL_VOICE_MAX_ATTEMPTS` | `3` | 한 일감을 내주는 최대 횟수 |
| `BODEUL_VOICE_AUDIO_URL_TTL` | `10m` | 작업기에 주는 녹음 주소의 수명 |
| `BODEUL_VOICE_UPLOAD_URL_TTL` | `15m` | 앱에 주는 올리기 주소의 수명 |
| `BODEUL_VOICE_MAX_AUDIO_BYTES` | `209715200` | 녹음 크기 한도. 200MB 보다 크게 잡아도 200MB 다 |
| `BODEUL_VOICE_DRAFT_RETENTION` | `24h` | 초안 보관 기간. 24시간보다 길게 잡아도 24시간이다 |
| `BODEUL_VOICE_MAX_DRAFTS_PER_SESSION_PER_DAY` | `10` | 한 동행에서 하루에 만들 수 있는 초안 수 |
