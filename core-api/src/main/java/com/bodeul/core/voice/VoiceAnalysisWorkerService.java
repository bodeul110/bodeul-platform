package com.bodeul.core.voice;

import java.net.URI;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;

/** 분석 작업기가 쓰는 창구 세 개. 약속은 docs/architecture/voice-analysis-worker-contract.md 에 있다. */
interface VoiceAnalysisWorkerService {

    Optional<Job> claim(String workerId);

    void complete(UUID jobId, int attempt, JsonNode result);

    void fail(UUID jobId, int attempt, String code, boolean retryable);

    record Job(
            UUID id,
            int attempt,
            URI audioUrl,
            String department,
            Integer speakers,
            LocalDate consultDate) {
    }
}
