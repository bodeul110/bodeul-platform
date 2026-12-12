package com.bodeul.core.voice;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 분석 작업기 전용 창구. 사용자 로그인이 아니라 작업기 열쇠로만 들어온다.
 * 작업기가 스스로 일감을 가져가므로 이 서버에서 작업기 쪽으로 나가는 연결은 없다.
 */
@RestController
@RequestMapping(VoiceAnalysisWorkerController.BASE_PATH)
@Profile("(preview | voice-analysis-test) & !production")
@ConditionalOnProperty(name = "bodeul.voice-analysis.enabled", havingValue = "true")
class VoiceAnalysisWorkerController {

    static final String BASE_PATH = "/api/internal/voice-analysis/jobs";

    private final VoiceAnalysisWorkerService workerService;

    VoiceAnalysisWorkerController(VoiceAnalysisWorkerService workerService) {
        this.workerService = workerService;
    }

    @PostMapping("/claim")
    ResponseEntity<JobView> claim(@RequestBody(required = false) ClaimRequest request) {
        return workerService.claim(request == null ? null : request.workerId())
                .map(job -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .body(new JobView(
                                job.id(),
                                job.attempt(),
                                job.audioUrl().toString(),
                                job.department(),
                                job.speakers(),
                                job.consultDate(),
                                null)))
                .orElseGet(() -> ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build());
    }

    @PostMapping("/{jobId}/result")
    ResponseEntity<Void> result(@PathVariable UUID jobId, @RequestBody ResultRequest request) {
        workerService.complete(jobId, request.attempt() == null ? 0 : request.attempt(), request.result());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/{jobId}/failure")
    ResponseEntity<Void> failure(@PathVariable UUID jobId, @RequestBody FailureRequest request) {
        workerService.fail(
                jobId,
                request.attempt() == null ? 0 : request.attempt(),
                request.code(),
                Boolean.TRUE.equals(request.retryable()));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    record ClaimRequest(@JsonProperty("worker_id") String workerId) {
    }

    record ResultRequest(Integer attempt, JsonNode result) {
    }

    /** message 는 사람이 읽는 한 줄이다. 저장하지 않고 받기만 한다. */
    record FailureRequest(Integer attempt, String code, String message, Boolean retryable) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    record JobView(
            @JsonProperty("job_id") UUID jobId,
            int attempt,
            @JsonProperty("audio_url") String audioUrl,
            String department,
            Integer speakers,
            @JsonProperty("consult_date") LocalDate consultDate,
            Map<String, String> questions) {
    }
}
