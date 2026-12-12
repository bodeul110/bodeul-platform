# 진료 녹음과 리포트 초안: 개발 Preview

실제 진료가 아닌 **테스트 음성 전용**이다. 앱과 서버 모두 기본값은 꺼짐이다. 이 변경만으로는 배포, DB 변경, 권한 부여나 녹음 전송이 일어나지 않는다.

## 설계 판단

- 작업 목적: [#420](https://github.com/bodeul110/bodeul-platform/issues/420)의 진료 보조 녹음과 내부 STT를 매니저가 직접 검토할 수 있게 한다.
- 선택한 방식: Core API가 세션 권한과 대기열을 관리한다. 앱과 별도 분석 작업기는 서명 주소로만 개발용 비공개 저장소의 음성 파일에 접근한다.
- 대안: 기존 수동 입력만 유지하거나 네이버 클라우드 STT를 연동하는 방식이다. 이번 PR은 네이버 연동이 아니라 전달받은 맥미니 작업기를 실험하는 경로다.
- 선택 이유: 현재 규모에서는 별도 공개 추론 서버나 앱 내 모델 없이 기존 동행·리포트 저장 경로를 유지할 수 있다. 작업기 장애 중에도 직접 입력할 수 있다.
- 리스크: 화자·수치·약품명 오인식, 전송 중단, 작업기 장애 시 원문 파기 지연이 있다. 실제 녹음 동의, 위탁·처리 범위, 보관·삭제 검증과 공급자 결정은 별도다.

[서버 원본](https://github.com/Kolopen/bodeul-P/commit/922b2e5fe6f7ecbf732f97f2354ee9dc32e25c0c)과 [외부 분석 작업기](https://github.com/Kolopen/-AI/tree/e7f88a5c2fbabf9fca80bb90ca2e9c54772caf9b)를 기준으로 [매니저·작업기 계약](../architecture/voice-analysis-worker-contract.md)을 연결한다. 작업기 모델, 실행 바이너리와 비밀값은 포함하지 않는다. 관리자 웹과 환자·보호자 리포트 API에는 초안 조회 권한을 추가하지 않는다.

## 매니저 흐름

1. [진료 보조](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-11481)에서 녹음과 [직접 입력](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-11763)을 전환한다. 예약 요청 사항은 화면에만 보여 준다. 별도 보호자 질문 데이터가 없어 작업기에 질문을 보내지 않는다.
2. 실제 서버 단계가 `CONSULTATION_SUPPORT`인 담당 매니저만 테스트 안내를 확인하고 마이크를 켤 수 있다. 녹음은 최대 30분이다. 정지 시 기기 저장 후 전송하고, 화면을 벗어나면 녹음을 멈춰 기기에만 둔다. 마이크 거부 시 직접 입력을 계속할 수 있다.
3. 전송 대기분은 앱 백업 제외 영역에서 계정·동행별로 분리한다. 같은 기기에서 재진입하면 같은 요청 번호로 재전송하거나 폐기한다. 앱 시작 시 비정상 종료된 임시 파일과 24시간이 지난 파일을 정리한다. 성공한 전송은 대기 파일을 삭제한다.
4. [초안 검토](https://www.figma.com/design/fqwi44prjEgVFZhaM6LuzS?node-id=1-11847)에서 요약별 원문·시각, 화자 경고와 대화록을 확인한다. 빈 항목만 제안하고 기존 값은 보존한다. 명시적으로 반영해야 입력란이 바뀐다. 환자·보호자에게 자동 전송하지 않는다.
5. 진료 보조와 진료 정리에는 진료 메모를, 매니저 일지에는 진료·복약·다음 진료 항목을 제안한다. 일지 요약과 복약 대조 판단은 매니저가 작성한다. 일지에 반영한 초안은 기존 리포트 제출 성공 후에만 확정을 요청한다. 반영과 최종 제출은 다른 동작이다.

## 개발 연결 순서

1. V28은 별도 환자 최종 확인 작업과 조율한다. **V28이 반영되기 전에는 원격 V29를 먼저 실행하지 않는다.** 순서가 바뀌면 미적용 변경의 번호를 먼저 정리하고 격리 DB에서 재검증한다. 배포와 DB 적용은 별도 승인 경로를 사용한다.
2. 개발 DB에 V29 적용 후 `bodeul-dev`의 국내 리전 전용 비공개 버킷(`bodeul-dev-voice-…`)을 준비한다. 공개 접근을 차단하고 하루 지난 객체 삭제 규칙과 복구본·버전 보관 설정을 확인한다. Preview 실행 계정에만 해당 객체 생성·읽기·삭제와 자체 서명(`iam.serviceAccounts.signBlob`) 권한을 설정한다.
3. 개발 Secret Manager의 `bodeul-core-api-preview-voice-worker-key`에 32자 이상 무작위 키를 준비한다. Preview 배포 환경 변수 `VOICE_WORKER_KEY_VERSION`에는 숫자 버전만, `VOICE_RECORDING_BUCKET`에는 버킷 이름만 지정한다. `BODEUL_VOICE_ANALYSIS_ENABLED=true`로 승인된 Preview 배포를 진행한다. 로컬·운영 프로필에서는 열지 않는다.
4. 맥미니에는 `VOICE_WORKER_URL`(Preview HTTPS 원점), `VOICE_WORKER_KEY`(동일한 키를 보안 경로로 제공), `VOICE_API_AUDIO_HOSTS=storage.googleapis.com`을 설정한다. 키나 서명 주소를 앱·PR·로그에 넣지 않는다.
5. 개발 Firebase와 App Check를 준비하고 `.\gradlew.bat -PbodeulVoicePreviewEnabled=true assembleDebug --console=plain`으로 빌드한다. 합성 음성으로 업로드, 맥미니 처리, 검토·수정, 최종 제출, 폐기와 접근 차단을 같은 동행에서 확인한다.
6. 중단할 때는 새 녹음을 막고 대기 작업과 원문·파일 삭제를 확인한 다음 작업기를 정지한다. Preview 플래그를 끄고 재배포한다. 비활성화 자체는 데이터 삭제가 아니다. V29 롤백은 파기되지 않은 초안이 남아 있으면 거부된다.

## 검증 범위

- 로컬: Android 단위 테스트와 API 34 에뮬레이터의 진료 보조·정리·일지 화면, Core API 인증·초안·작업기 계약, PostgreSQL 17 격리 DB 적용·작업 배분·파기·롤백, 컨테이너 빌드.
- 연결 후 확인: 실제 개발 계정·App Check, GCS 서명과 PUT·GET·삭제, 맥미니 음성 처리, 실제 기기 녹음·중단·재시도. 저장소 수명 주기와 작업기 중단 중의 DB 원문 파기도 별도로 확인한다.
