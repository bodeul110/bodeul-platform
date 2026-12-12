# 맥미니 음성 작업기 연결 (개발 전용)

이미 `~/bodeul-voice`에 설치한 맥미니 한 대가 대상이다. **개발 서버 활성화 안내와 작업기 키를 모두 받기 전에는 설정을 바꾸거나 재시작하지 않는다.** 연결 확인은 실제 환자·의료진의 음성이 없는 합성 녹음으로만 진행한다.

## 준비 확인

맥미니의 터미널에서 아래 항목을 확인한다. 설치 파일이 없으면 [설치 문서](https://github.com/Kolopen/-AI/blob/e7f88a5c2fbabf9fca80bb90ca2e9c54772caf9b/deploy/macos/README.md)와 작업기 버전부터 확인한다. 포트 개방이나 외부에서 맥미니로 접속할 필요는 없다.

```sh
test -x ~/bodeul-voice/venv/bin/voice-worker && echo '작업기 설치 확인'
~/bodeul-voice/code/deploy/macos/service.sh status
curl -fsS --max-time 20 https://bodeul-core-api-preview-cyvvxy3kia-an.a.run.app/health
```

`UP`은 서버가 응답한다는 뜻이다. 작업기 인증이나 분석 성공을 의미하지 않는다.

## 연결

1. 맥미니에서 `chmod 600 ~/bodeul-voice/env`를 실행한 뒤 `nano ~/bodeul-voice/env`로 연다. 기존 모델과 `VOICE_API_KEY`는 그대로 둔다. 아래 다섯 항목만 변경하거나 추가하고 같은 이름을 중복해서 적지 않는다. 기기 이름 대신 개발용 작업기 ID를 쓴다.

   ```dotenv
   VOICE_MODE=worker
   VOICE_WORKER_ID=macmini-preview-01
   VOICE_WORKER_URL=https://bodeul-core-api-preview-cyvvxy3kia-an.a.run.app
   VOICE_API_AUDIO_HOSTS=storage.googleapis.com
   VOICE_WORKER_KEY=<별도 보안 경로로 받은 개발 작업기 키>
   ```

2. 마지막 줄의 꺾쇠 부분을 키로 바꾼 뒤 저장한다. 서버 주소에 `/api`를 붙이지 않는다. 키를 명령줄이나 대화방에 입력하지 않는다. 설정 파일과 로그 화면도 공유하지 않는다.
3. 기존 서비스가 등록돼 있다면 아래 명령을 순서대로 실행한다. 등록 전이라면 처음 한 번만 `restart` 대신 `install`을 쓴다. 작업기 모드에서는 기존 로컬 분석 서버가 함께 실행되지 않는다.

   ```sh
   ~/bodeul-voice/code/deploy/macos/service.sh restart
   ~/bodeul-voice/code/deploy/macos/service.sh status
   ```

## 확인과 복구

- 작업기 시작을 확인한 뒤 개발 담당자에게 **시작 시각과 상태**만 전달한다. 담당자는 서버에서 일감 요청의 응답을 확인한다. 대기 중 `204`는 정상이다. `401`이면 키를 다시 확인하고, `404`이면 주소와 서버 활성화 여부를 먼저 확인한다.
- 개발 매니저 앱에서 합성 녹음을 한 건 보내고 초안이 검토 화면까지 돌아오는지 확인한다. 완료 시각과 성공 여부만 공유한다. 키·인증 헤더·서명 URL·대화록은 공유하지 않는다.
- 중지할 때는 새 녹음을 먼저 막고 처리 중인 일감과 원문 정리를 확인한다. 이전에 로컬 서버로 쓰던 기기라면 `VOICE_MODE=server`로 복구하고 작업기용 키·주소·호스트·식별자 설정을 지운 뒤 재시작한다.

[서버와 작업기 계약](../architecture/voice-analysis-worker-contract.md#3-분석-작업기-창구) · [개발 검증 순서](../design/consultation-voice-preview.md#개발-연결-순서)
