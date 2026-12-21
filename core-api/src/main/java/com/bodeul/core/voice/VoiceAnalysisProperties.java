package com.bodeul.core.voice;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("bodeul.voice-analysis")
public class VoiceAnalysisProperties {

    /** 표가 허락하는 가장 긴 보관 기간. 이보다 길게 잡아도 이 값으로 줄인다. */
    static final Duration MAX_DRAFT_RETENTION = Duration.ofHours(24);
    /** 표가 허락하는 가장 큰 녹음. */
    static final long MAX_AUDIO_BYTES_LIMIT = 200L * 1024L * 1024L;

    /** 분석 작업기와 맞춘 열쇠. 비어 있으면 작업기 창구를 닫아 둔다. */
    private String workerKey = "";
    /** 일감을 내준 뒤 결과를 기다리는 시간. 가장 긴 녹음이 끝나고도 남아야 한다. */
    private Duration lease = Duration.ofMinutes(60);
    /** 한 일감을 내주는 최대 횟수. 넘기면 실패로 끝낸다. */
    private int maxAttempts = 3;
    /** 작업기에 주는 녹음 주소의 수명. 내려받을 시간만 있으면 된다. */
    private Duration audioUrlTtl = Duration.ofMinutes(10);
    /** 녹음을 두는 버킷. 비어 있으면 녹음 주소를 만들 수 없다. */
    private String recordingBucket = "";
    /** 앱에 주는 올리기 주소의 수명. */
    private Duration uploadUrlTtl = Duration.ofMinutes(15);
    /** 녹음 한 건의 최대 크기(바이트). */
    private long maxAudioBytes = MAX_AUDIO_BYTES_LIMIT;
    /** 초안(대화록 포함)을 두는 기간. 지나면 결과 원문을 파기한다. */
    private Duration draftRetention = MAX_DRAFT_RETENTION;
    /** 한 동행에서 하루에 만들 수 있는 초안 수. */
    private int maxDraftsPerSessionPerDay = 10;

    public String getWorkerKey() {
        return workerKey;
    }

    public void setWorkerKey(String workerKey) {
        this.workerKey = workerKey == null ? "" : workerKey.trim();
    }

    public Duration getLease() {
        return lease;
    }

    public void setLease(Duration lease) {
        this.lease = lease;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(int maxAttempts) {
        this.maxAttempts = maxAttempts;
    }

    public Duration getAudioUrlTtl() {
        return audioUrlTtl;
    }

    public void setAudioUrlTtl(Duration audioUrlTtl) {
        this.audioUrlTtl = audioUrlTtl;
    }

    public String getRecordingBucket() {
        return recordingBucket;
    }

    public void setRecordingBucket(String recordingBucket) {
        this.recordingBucket = recordingBucket == null ? "" : recordingBucket.trim();
    }

    public Duration getUploadUrlTtl() {
        return uploadUrlTtl;
    }

    public void setUploadUrlTtl(Duration uploadUrlTtl) {
        this.uploadUrlTtl = uploadUrlTtl;
    }

    public long getMaxAudioBytes() {
        return Math.max(1L, Math.min(maxAudioBytes, MAX_AUDIO_BYTES_LIMIT));
    }

    public void setMaxAudioBytes(long maxAudioBytes) {
        this.maxAudioBytes = maxAudioBytes;
    }

    public Duration getDraftRetention() {
        if (draftRetention == null || draftRetention.isNegative() || draftRetention.isZero()
                || draftRetention.compareTo(MAX_DRAFT_RETENTION) > 0) {
            return MAX_DRAFT_RETENTION;
        }
        return draftRetention;
    }

    public void setDraftRetention(Duration draftRetention) {
        this.draftRetention = draftRetention;
    }

    public int getMaxDraftsPerSessionPerDay() {
        return maxDraftsPerSessionPerDay;
    }

    public void setMaxDraftsPerSessionPerDay(int maxDraftsPerSessionPerDay) {
        this.maxDraftsPerSessionPerDay = maxDraftsPerSessionPerDay;
    }
}
