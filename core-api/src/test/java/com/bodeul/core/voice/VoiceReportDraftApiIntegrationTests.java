package com.bodeul.core.voice;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.bodeul.core.auth.AppCheckTokenVerifier;
import com.bodeul.core.auth.AppUserRepository;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.auth.FirebaseTokenVerifier;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "bodeul.voice-analysis.enabled=true",
        "bodeul.app-check.mode=observe",
        "bodeul.voice-analysis.worker-key=" + VoiceReportDraftApiIntegrationTests.WORKER_KEY})
@AutoConfigureMockMvc
@ActiveProfiles({"local", "voice-report-draft-test"})
@Import(VoiceReportDraftApiIntegrationTests.ApiTestConfiguration.class)
class VoiceReportDraftApiIntegrationTests {

    static final String WORKER_KEY = "test-worker-key-0123456789abcdef0123456789abcdef";
    private static final UUID USER_ID = UUID.fromString("4b2e39de-12de-422c-b6a4-c57a805b1666");
    private static final UUID SESSION_ID = UUID.fromString("ae9bcf19-58e4-4e61-8253-06913adbbeb9");
    private static final UUID DRAFT_ID = UUID.fromString("0d9f6c0e-3b0e-4d9c-9a51-6c6a3f1b2a10");
    private static final UUID CLIENT_REQUEST_ID = UUID.fromString("9b047d55-e774-4c20-bb09-5eb31008e920");
    private static final String BASE = "/api/companion-sessions/{sessionId}/voice-report-drafts";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MutableDraftService draftService;

    @BeforeEach
    void reset() {
        draftService.reset();
    }

    @Test
    void draftApiNeedsASignedInUserAndTheWorkerKeyDoesNotCount() throws Exception {
        mockMvc.perform(get(BASE, SESSION_ID))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("missing_authorization"));
        mockMvc.perform(get(BASE + "/{draftId}", SESSION_ID, DRAFT_ID)
                        .header("Authorization", "Bearer " + WORKER_KEY))
                .andExpect(status().isUnauthorized());

        assertThat(draftService.calls).isZero();
    }

    @Test
    void voiceDoesNotInheritObserveMode() throws Exception {
        mockMvc.perform(get(BASE, SESSION_ID).header("Authorization", "Bearer valid-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("missing_app_check"));
        assertThat(draftService.calls).isZero();
    }

    @Test
    void createReturnsTheDraftAndWhereToUploadTheRecording() throws Exception {
        mockMvc.perform(post(BASE, SESSION_ID)
                        .header("Authorization", "Bearer valid-token").header("X-Firebase-AppCheck", "app-token")
                        .contentType("application/json")
                        .content("""
                                {"clientRequestId": "%s", "contentType": "audio/mp4", "sizeBytes": 1048576,
                                 "speakers": 2, "consultDate": "2026-12-08"}
                                """.formatted(CLIENT_REQUEST_ID)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.draft.id").value(DRAFT_ID.toString()))
                .andExpect(jsonPath("$.draft.companionSessionId").value(SESSION_ID.toString()))
                .andExpect(jsonPath("$.draft.status").value("UPLOADING"))
                .andExpect(jsonPath("$.upload.url").value("https://storage.example/recording?signature=test"))
                .andExpect(jsonPath("$.upload.method").value("PUT"))
                .andExpect(jsonPath("$.upload.headers['Content-Type']").value("audio/mp4"))
                .andExpect(jsonPath("$.upload.expiresAt").value("2026-12-08T16:45:00Z"));

        assertThat(draftService.lastUser.id()).isEqualTo(USER_ID);
        assertThat(draftService.lastSessionId).isEqualTo(SESSION_ID);
        assertThat(draftService.lastCommand).isEqualTo(new VoiceReportDraftService.CreateCommand(
                CLIENT_REQUEST_ID, "audio/mp4", 1_048_576L, 2, "2026-12-08"));
    }

    @Test
    void readyDraftIsReturnedInTheReportFormShape() throws Exception {
        mockMvc.perform(get(BASE + "/{draftId}", SESSION_ID, DRAFT_ID)
                        .header("Authorization", "Bearer valid-token").header("X-Firebase-AppCheck", "app-token"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.reportDraft.treatmentNotes").value("[00:10] 합성 진료 문장"))
                .andExpect(jsonPath("$.reportDraft.nextVisitAt").value("2026-12-15"))
                .andExpect(jsonPath("$.reportSummary[0].kind").value("duration"))
                .andExpect(jsonPath("$.reportSummary[0].label").value("약"))
                .andExpect(jsonPath("$.reportSummary[0].value").value("5일"))
                .andExpect(jsonPath("$.reportSummary[0].atMs").value(20000))
                .andExpect(jsonPath("$.speakerReviewNeeded").value(false))
                .andExpect(jsonPath("$.transcript[0].startMs").value(10000))
                .andExpect(jsonPath("$.transcript[0].role").value("DOCTOR"));

        assertThat(draftService.lastDraftId).isEqualTo(DRAFT_ID);
    }

    @Test
    void listQueueConfirmAndDiscardReachTheService() throws Exception {
        mockMvc.perform(get(BASE, SESSION_ID).header("Authorization", "Bearer valid-token").header("X-Firebase-AppCheck", "app-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.drafts[0].id").value(DRAFT_ID.toString()));
        for (String action : List.of("queue", "confirm", "discard")) {
            mockMvc.perform(post(BASE + "/{draftId}/" + action, SESSION_ID, DRAFT_ID)
                            .header("Authorization", "Bearer valid-token").header("X-Firebase-AppCheck", "app-token"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.id").value(DRAFT_ID.toString()));
            assertThat(draftService.lastAction).isEqualTo(action);
        }
    }

    @Test
    void serviceRefusalsKeepTheirStatusAndCode() throws Exception {
        draftService.failure = VoiceAnalysisException.draftPermissionDenied();
        mockMvc.perform(get(BASE + "/{draftId}", SESSION_ID, DRAFT_ID)
                        .header("Authorization", "Bearer valid-token").header("X-Firebase-AppCheck", "app-token"))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.error").value("voice_report_draft_permission_denied"));

        draftService.failure = VoiceAnalysisException.recordingNotUploaded();
        mockMvc.perform(post(BASE + "/{draftId}/queue", SESSION_ID, DRAFT_ID)
                        .header("Authorization", "Bearer valid-token").header("X-Firebase-AppCheck", "app-token"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("voice_recording_not_uploaded"));

        draftService.failure = VoiceAnalysisException.draftLimitExceeded();
        mockMvc.perform(post(BASE, SESSION_ID)
                        .header("Authorization", "Bearer valid-token").header("X-Firebase-AppCheck", "app-token")
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error").value("voice_report_draft_limit_exceeded"));

        draftService.failure = new DataAccessResourceFailureException("연결 실패");
        mockMvc.perform(get(BASE, SESSION_ID).header("Authorization", "Bearer valid-token").header("X-Firebase-AppCheck", "app-token"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("voice_report_draft_database_failure"));
    }

    @Test
    void malformedRequestsAreBadRequests() throws Exception {
        mockMvc.perform(post(BASE, SESSION_ID)
                        .header("Authorization", "Bearer valid-token").header("X-Firebase-AppCheck", "app-token")
                        .contentType("application/json")
                        .content("{\"clientRequestId\": \"not-a-uuid\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_voice_report_draft_request"));
        mockMvc.perform(get(BASE + "/{draftId}", SESSION_ID, "not-a-uuid")
                        .header("Authorization", "Bearer valid-token").header("X-Firebase-AppCheck", "app-token"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_voice_report_draft_request"));

        assertThat(draftService.calls).isZero();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ApiTestConfiguration {

        @Bean
        @Primary
        FirebaseTokenVerifier draftTestFirebaseTokenVerifier() {
            return idToken -> {
                if ("valid-token".equals(idToken)) {
                    return new FirebaseTokenVerifier.VerifiedToken("firebase-manager-1");
                }
                throw new FirebaseTokenVerifier.InvalidTokenException();
            };
        }

        @Bean
        @Primary
        AppCheckTokenVerifier draftTestAppCheckTokenVerifier() {
            return token -> new AppCheckTokenVerifier.VerifiedToken("test-app");
        }

        @Bean
        AppUserRepository draftTestAppUserRepository() {
            return firebaseUid -> Optional.of(new AppUserRepository.AppUser(
                    USER_ID,
                    firebaseUid,
                    AppUserRole.MANAGER));
        }

        @Bean
        MutableDraftService mutableDraftService() {
            return new MutableDraftService();
        }
    }

    static final class MutableDraftService implements VoiceReportDraftService {
        private AppUserRepository.AppUser lastUser;
        private UUID lastSessionId;
        private UUID lastDraftId;
        private CreateCommand lastCommand;
        private String lastAction;
        private RuntimeException failure;
        private int calls;

        void reset() {
            lastUser = null;
            lastSessionId = null;
            lastDraftId = null;
            lastCommand = null;
            lastAction = null;
            failure = null;
            calls = 0;
        }

        @Override
        public CreatedDraft create(AppUserRepository.AppUser appUser, UUID sessionId, CreateCommand command) {
            record(appUser, sessionId, null, "create");
            lastCommand = command;
            return new CreatedDraft(
                    view("UPLOADING", false),
                    new UploadView(
                            "https://storage.example/recording?signature=test",
                            "PUT",
                            Map.of("Content-Type", "audio/mp4"),
                            "2026-12-08T16:45:00Z"));
        }

        @Override
        public DraftView queue(AppUserRepository.AppUser appUser, UUID sessionId, UUID draftId) {
            record(appUser, sessionId, draftId, "queue");
            return view("QUEUED", false);
        }

        @Override
        public DraftView get(AppUserRepository.AppUser appUser, UUID sessionId, UUID draftId) {
            record(appUser, sessionId, draftId, "get");
            return view("READY", true);
        }

        @Override
        public List<DraftView> list(AppUserRepository.AppUser appUser, UUID sessionId) {
            record(appUser, sessionId, null, "list");
            return List.of(view("READY", false));
        }

        @Override
        public DraftView confirm(AppUserRepository.AppUser appUser, UUID sessionId, UUID draftId) {
            record(appUser, sessionId, draftId, "confirm");
            return view("CONFIRMED", false);
        }

        @Override
        public DraftView discard(AppUserRepository.AppUser appUser, UUID sessionId, UUID draftId) {
            record(appUser, sessionId, draftId, "discard");
            return view("DISCARDED", false);
        }

        private void record(AppUserRepository.AppUser appUser, UUID sessionId, UUID draftId, String action) {
            calls++;
            lastUser = appUser;
            lastSessionId = sessionId;
            lastDraftId = draftId;
            lastAction = action;
            if (failure != null) {
                throw failure;
            }
        }

        private DraftView view(String status, boolean withContent) {
            return new DraftView(
                    DRAFT_ID,
                    SESSION_ID,
                    status,
                    null,
                    "2026-12-08T16:30:00Z",
                    "2026-12-09T16:30:00Z",
                    withContent
                            ? new ReportDraftView("", "[00:10] 합성 진료 문장", "", "", "", "", "2026-12-15", "")
                            : null,
                    withContent
                            ? List.of(new SummaryItemView("duration", "약", "5일", 20_000L, "합성 복약 문장", null))
                            : null,
                    withContent ? Boolean.FALSE : null,
                    withContent ? List.of(new TranscriptLineView(10_000L, "DOCTOR", "합성 진료 문장")) : null);
        }
    }
}
