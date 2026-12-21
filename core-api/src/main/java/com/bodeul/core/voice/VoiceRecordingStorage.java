package com.bodeul.core.voice;

import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.OptionalLong;

/** 진료 녹음을 두는 곳. 녹음 내용은 서버를 거치지 않는다. 올리고 받는 주소만 만들어 준다. */
interface VoiceRecordingStorage {

    /**
     * 앱이 녹음을 바로 올릴 주소를 만든다. 정해진 형식과 크기까지만, 한 번만 올릴 수 있다.
     * 앱은 돌려받은 헤더를 그대로 붙여 PUT 으로 올려야 한다.
     */
    UploadTarget createUploadUrl(String storagePath, String contentType, long maxBytes, Duration ttl);

    /** 올라온 녹음의 크기. 아직 없으면 비어 있다. */
    OptionalLong findSize(String storagePath);

    /** 분석 작업기가 녹음을 받아 갈 주소를 만든다. 수명이 짧다. */
    URI createDownloadUrl(String storagePath, Duration ttl);

    void delete(String storagePath);

    record UploadTarget(URI url, Map<String, String> headers) {
    }
}
