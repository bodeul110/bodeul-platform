package com.bodeul.core.voice;

import java.net.URI;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import com.bodeul.core.auth.AppCheckTokenVerifier;
import com.bodeul.core.auth.AppUserRepository;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.auth.FirebaseTokenVerifier;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"bodeul.voice-analysis.enabled=true",
        "bodeul.voice-analysis.worker-key=" + VoiceAnalysisWorkerApiIntegrationTests.WORKER_KEY})
@AutoConfigureMockMvc
@ActiveProfiles({"local", "voice-analysis-test"})
@Import(VoiceAnalysisWorkerApiIntegrationTests.ApiTestConfiguration.class)
class VoiceAnalysisWorkerApiIntegrationTests {

    static final String WORKER_KEY = "test-worker-key-0123456789abcdef0123456789abcdef";
    private static final String AUTHORIZATION = "Bearer " + WORKER_KEY;
    private static final String CLAIM = "/api/internal/voice-analysis/jobs/claim";
    private static final UUID JOB_ID = UUID.fromString("0d9f6c0e-3b0e-4d9c-9a51-6c6a3f1b2a10");
    private static final String RESULT_BODY = """
            {"attempt": 2, "result": {"report_draft": {"medication_notes": "3일 약"},
             "speakers": [], "transcript": [], "meta": {"engine": "test"}}}
            """;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MutableWorkerService workerService;

    @BeforeEach
    void reset() {
        workerService.reset();
    }

    @Test
    void workerWindowRejectsRequestsWithoutTheWorkerKey() throws Exception {
        mockMvc.perform(post(CLAIM).contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.error").value("invalid_worker_key"));

        mockMvc.perform(post(CLAIM)
                        .header("Authorization", "Bearer " + WORKER_KEY + "x")
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("invalid_worker_key"));

        assertThat(workerService.claims).isZero();
    }

    @Test
    void signedInUserCannotUseTheWorkerWindow() throws Exception {
        // 사용자 토큰은 이 경로에서 검증조차 하지 않는다. 작업기 열쇠가 아니면 전부 401 이다.
        mockMvc.perform(post(CLAIM)
                        .header("Authorization", "Bearer valid-user-token")
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("invalid_worker_key"));

        assertThat(workerService.claims).isZero();
    }

    @Test
    void workerKeyGrantsNothingOutsideTheWorkerWindow() throws Exception {
        mockMvc.perform(get("/api/companion-sessions").header("Authorization", AUTHORIZATION))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("invalid_firebase_token"));
    }

    @Test
    void claimAnswersNoContentWhenNothingWaits() throws Exception {
        mockMvc.perform(post(CLAIM)
                        .header("Authorization", AUTHORIZATION)
                        .contentType("application/json")
                        .content("{\"worker_id\": \"macmini-1\"}"))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().string(""));

        assertThat(workerService.lastWorkerId).isEqualTo("macmini-1");
    }

    @Test
    void claimReturnsTheJobInTheAgreedShape() throws Exception {
        workerService.next = new VoiceAnalysisWorkerService.Job(
                JOB_ID,
                2,
                URI.create("https://storage.googleapis.com/recordings/a?X-Goog-Signature=abc"),
                "신경과",
                3,
                LocalDate.of(2026, 12, 8));

        mockMvc.perform(post(CLAIM).header("Authorization", AUTHORIZATION))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.job_id").value(JOB_ID.toString()))
                .andExpect(jsonPath("$.attempt").value(2))
                .andExpect(jsonPath("$.audio_url")
                        .value("https://storage.googleapis.com/recordings/a?X-Goog-Signature=abc"))
                .andExpect(jsonPath("$.department").value("신경과"))
                .andExpect(jsonPath("$.speakers").value(3))
                .andExpect(jsonPath("$.consult_date").value("2026-12-08"))
                .andExpect(jsonPath("$.questions").value(nullValue()));
    }

    @Test
    void resultPassesAttemptAndBodyThrough() throws Exception {
        mockMvc.perform(post("/api/internal/voice-analysis/jobs/{jobId}/result", JOB_ID)
                        .header("Authorization", AUTHORIZATION)
                        .contentType("application/json")
                        .content(RESULT_BODY))
                .andExpect(status().isNoContent());

        assertThat(workerService.lastJobId).isEqualTo(JOB_ID);
        assertThat(workerService.lastAttempt).isEqualTo(2);
        assertThat(workerService.lastResult.path("report_draft").path("medication_notes").asText())
                .isEqualTo("3일 약");
    }

    @Test
    void lateResultIsRejectedWithConflict() throws Exception {
        workerService.failure = VoiceAnalysisException.jobNotOwned();

        mockMvc.perform(post("/api/internal/voice-analysis/jobs/{jobId}/result", JOB_ID)
                        .header("Authorization", AUTHORIZATION)
                        .contentType("application/json")
                        .content(RESULT_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("voice_analysis_job_not_owned"));
    }

    @Test
    void unknownJobIsNotFound() throws Exception {
        workerService.failure = VoiceAnalysisException.jobNotFound();

        mockMvc.perform(post("/api/internal/voice-analysis/jobs/{jobId}/failure", JOB_ID)
                        .header("Authorization", AUTHORIZATION)
                        .contentType("application/json")
                        .content("{\"attempt\": 1, \"code\": \"no_speech\", \"retryable\": false}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("voice_analysis_job_not_found"));

        mockMvc.perform(post("/api/internal/voice-analysis/jobs/not-a-uuid/result")
                        .header("Authorization", AUTHORIZATION)
                        .contentType("application/json")
                        .content(RESULT_BODY))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("voice_analysis_job_not_found"));
    }

    @Test
    void failurePassesCodeAndRetryableThrough() throws Exception {
        mockMvc.perform(post("/api/internal/voice-analysis/jobs/{jobId}/failure", JOB_ID)
                        .header("Authorization", AUTHORIZATION)
                        .contentType("application/json")
                        .content("""
                                {"attempt": 1, "code": "audio_download_failed",
                                 "message": "녹음을 받아 오지 못했습니다.", "retryable": true}
                                """))
                .andExpect(status().isNoContent());

        assertThat(workerService.lastJobId).isEqualTo(JOB_ID);
        assertThat(workerService.lastAttempt).isEqualTo(1);
        assertThat(workerService.lastCode).isEqualTo("audio_download_failed");
        assertThat(workerService.lastRetryable).isTrue();
    }

    @Test
    void malformedBodyIsUnprocessableAndDoesNotEchoContent() throws Exception {
        mockMvc.perform(post("/api/internal/voice-analysis/jobs/{jobId}/result", JOB_ID)
                        .header("Authorization", AUTHORIZATION)
                        .contentType("application/json")
                        .content("{\"attempt\": 1, \"result\": \"환자가 한 말"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error").value("invalid_voice_analysis_request"))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("환자가 한 말"))));
    }

    @Test
    void databaseFailureIsReportedAsUnavailableSoTheWorkerRetries() throws Exception {
        workerService.failure = new DataAccessResourceFailureException("연결 실패");

        mockMvc.perform(post(CLAIM).header("Authorization", AUTHORIZATION))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("voice_analysis_database_failure"));
    }

    @TestConfiguration
    static class ApiTestConfiguration {

        @Bean
        @Primary
        FirebaseTokenVerifier voiceTestFirebaseTokenVerifier() {
            return idToken -> {
                if ("valid-user-token".equals(idToken)) {
                    return new FirebaseTokenVerifier.VerifiedToken("firebase-manager-1");
                }
                throw new FirebaseTokenVerifier.InvalidTokenException();
            };
        }

        @Bean
        @Primary
        AppCheckTokenVerifier voiceTestAppCheckTokenVerifier() {
            return token -> new AppCheckTokenVerifier.VerifiedToken("test-app");
        }

        @Bean
        AppUserRepository voiceTestAppUserRepository() {
            return firebaseUid -> Optional.of(new AppUserRepository.AppUser(
                    UUID.fromString("4b2e39de-12de-422c-b6a4-c57a805b1666"),
                    firebaseUid,
                    AppUserRole.MANAGER));
        }

        @Bean
        MutableWorkerService mutableWorkerService() {
            return new MutableWorkerService();
        }
    }

    static final class MutableWorkerService implements VoiceAnalysisWorkerService {
        private Job next;
        private RuntimeException failure;
        private int claims;
        private String lastWorkerId;
        private UUID lastJobId;
        private int lastAttempt;
        private JsonNode lastResult;
        private String lastCode;
        private boolean lastRetryable;

        void reset() {
            next = null;
            failure = null;
            claims = 0;
            lastWorkerId = null;
            lastJobId = null;
            lastAttempt = -1;
            lastResult = null;
            lastCode = null;
            lastRetryable = false;
        }

        @Override
        public Optional<Job> claim(String workerId) {
            claims++;
            lastWorkerId = workerId;
            if (failure != null) {
                throw failure;
            }
            return Optional.ofNullable(next);
        }

        @Override
        public void complete(UUID jobId, int attempt, JsonNode result) {
            lastJobId = jobId;
            lastAttempt = attempt;
            lastResult = result;
            if (failure != null) {
                throw failure;
            }
        }

        @Override
        public void fail(UUID jobId, int attempt, String code, boolean retryable) {
            lastJobId = jobId;
            lastAttempt = attempt;
            lastCode = code;
            lastRetryable = retryable;
            if (failure != null) {
                throw failure;
            }
        }
    }
}
