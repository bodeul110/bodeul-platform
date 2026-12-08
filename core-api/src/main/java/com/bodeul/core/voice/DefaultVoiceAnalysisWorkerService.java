package com.bodeul.core.voice;

import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("database")
class DefaultVoiceAnalysisWorkerService implements VoiceAnalysisWorkerService {

    private static final Logger LOGGER = LoggerFactory.getLogger(DefaultVoiceAnalysisWorkerService.class);
    private static final int MAX_WORKER_ID_LENGTH = 128;
    /** DB 제약(2MB)보다 먼저 걸러 낸다. 넘는 결과는 저장하지 못한다. */
    private static final int MAX_RESULT_CHARACTERS = 1_500_000;
    private static final Pattern ERROR_CODE = Pattern.compile("^[a-z][a-z0-9_]{0,63}$");
    private static final List<String> REQUIRED_OBJECTS = List.of("report_draft", "meta");
    private static final List<String> REQUIRED_ARRAYS = List.of("speakers", "transcript");

    private final VoiceAnalysisJobRepository jobRepository;
    private final VoiceRecordingStorage recordingStorage;
    private final VoiceAnalysisProperties properties;

    DefaultVoiceAnalysisWorkerService(
            VoiceAnalysisJobRepository jobRepository,
            VoiceRecordingStorage recordingStorage,
            VoiceAnalysisProperties properties) {
        this.jobRepository = jobRepository;
        this.recordingStorage = recordingStorage;
        this.properties = properties;
    }

    @Override
    public Optional<Job> claim(String workerId) {
        Optional<VoiceAnalysisJobRepository.ClaimedJob> claimed = jobRepository.claim(
                normalizeWorkerId(workerId),
                properties.getLease(),
                properties.getMaxAttempts());
        if (claimed.isEmpty()) {
            return Optional.empty();
        }
        VoiceAnalysisJobRepository.ClaimedJob job = claimed.get();
        URI audioUrl;
        try {
            // 주소는 내줄 때마다 새로 만든다. 수명이 짧아 지난번 주소는 곧 죽는다.
            audioUrl = recordingStorage.createDownloadUrl(job.audioStoragePath(), properties.getAudioUrlTtl());
        } catch (RuntimeException exception) {
            // 녹음 주소를 못 만들면 작업기가 할 수 있는 일이 없다. 횟수가 남았으면 다시 대기로 돌린다.
            jobRepository.fail(job.id(), job.attempt(), "audio_url_unavailable", true, properties.getMaxAttempts());
            LOGGER.warn("voice_analysis_claim_failed job={} attempt={} reason=audio_url_unavailable",
                    job.id(), job.attempt());
            throw exception;
        }
        LOGGER.info("voice_analysis_claimed job={} attempt={}", job.id(), job.attempt());
        return Optional.of(new Job(
                job.id(),
                job.attempt(),
                audioUrl,
                job.department(),
                job.speakers(),
                job.consultDate()));
    }

    @Override
    public void complete(UUID jobId, int attempt, JsonNode result) {
        requireAttempt(attempt);
        String resultJson = requireResult(result);
        VoiceAnalysisJobRepository.Settlement settlement = jobRepository.complete(jobId, attempt, resultJson);
        requireAccepted(settlement);
        LOGGER.info("voice_analysis_completed job={} attempt={}", jobId, attempt);
        deleteRecording(jobId, settlement.audioStoragePath());
    }

    @Override
    public void fail(UUID jobId, int attempt, String code, boolean retryable) {
        requireAttempt(attempt);
        if (code == null || !ERROR_CODE.matcher(code).matches()) {
            throw VoiceAnalysisException.invalidRequest("실패 코드의 모양을 확인해 주세요.");
        }
        VoiceAnalysisJobRepository.Settlement settlement = jobRepository.fail(
                jobId,
                attempt,
                code,
                retryable,
                properties.getMaxAttempts());
        requireAccepted(settlement);
        LOGGER.info("voice_analysis_failed job={} attempt={} code={} finished={}",
                jobId, attempt, code, settlement.finished());
        if (settlement.finished()) {
            deleteRecording(jobId, settlement.audioStoragePath());
        }
    }

    private static void requireAttempt(int attempt) {
        if (attempt < 1) {
            throw VoiceAnalysisException.invalidRequest("attempt 는 1 이상이어야 합니다.");
        }
    }

    private static String requireResult(JsonNode result) {
        if (result == null || !result.isObject()) {
            throw VoiceAnalysisException.invalidRequest("result 는 객체여야 합니다.");
        }
        for (String name : REQUIRED_OBJECTS) {
            if (!result.path(name).isObject()) {
                throw VoiceAnalysisException.invalidRequest("결과에 빠진 칸이 있습니다: " + name);
            }
        }
        for (String name : REQUIRED_ARRAYS) {
            if (!result.path(name).isArray()) {
                throw VoiceAnalysisException.invalidRequest("결과에 빠진 칸이 있습니다: " + name);
            }
        }
        String json = result.toString();
        if (json.length() > MAX_RESULT_CHARACTERS) {
            throw VoiceAnalysisException.invalidRequest("결과가 너무 큽니다.");
        }
        return json;
    }

    private static void requireAccepted(VoiceAnalysisJobRepository.Settlement settlement) {
        switch (settlement.outcome()) {
            case ACCEPTED -> {
            }
            case NOT_FOUND -> throw VoiceAnalysisException.jobNotFound();
            case NOT_OWNED -> throw VoiceAnalysisException.jobNotOwned();
        }
    }

    /** 분석이 끝난 녹음은 바로 지운다. 못 지워도 결과는 이미 받았으므로 작업기에는 성공으로 답한다. */
    private void deleteRecording(UUID jobId, String storagePath) {
        if (storagePath == null) {
            return;
        }
        try {
            recordingStorage.delete(storagePath);
        } catch (RuntimeException exception) {
            // 남은 녹음은 버킷의 수명 규칙이 지운다. 경로에는 개인정보가 없지만 로그에는 일감 번호만 남긴다.
            LOGGER.warn("voice_recording_delete_failed job={}", jobId);
        }
    }

    private static String normalizeWorkerId(String workerId) {
        String normalized = workerId == null ? "" : workerId.strip();
        if (normalized.length() > MAX_WORKER_ID_LENGTH) {
            throw VoiceAnalysisException.invalidRequest("worker_id 가 너무 깁니다.");
        }
        return normalized.isEmpty() ? null : normalized;
    }
}
