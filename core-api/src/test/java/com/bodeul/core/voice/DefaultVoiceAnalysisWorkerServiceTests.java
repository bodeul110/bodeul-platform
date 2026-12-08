package com.bodeul.core.voice;

import java.net.URI;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DefaultVoiceAnalysisWorkerServiceTests {

    private static final UUID JOB_ID = UUID.fromString("0d9f6c0e-3b0e-4d9c-9a51-6c6a3f1b2a10");
    private static final String PATH = "voice-report-drafts/session/recording.m4a";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final FakeRepository repository = new FakeRepository();
    private final FakeStorage storage = new FakeStorage();
    private final VoiceAnalysisProperties properties = new VoiceAnalysisProperties();
    private final DefaultVoiceAnalysisWorkerService service =
            new DefaultVoiceAnalysisWorkerService(repository, storage, properties);

    @Test
    void claimHandsOutAShortLivedRecordingAddress() {
        properties.setLease(Duration.ofMinutes(45));
        properties.setMaxAttempts(4);
        properties.setAudioUrlTtl(Duration.ofMinutes(7));
        repository.next = new VoiceAnalysisJobRepository.ClaimedJob(
                JOB_ID, 1, PATH, "신경과", 2, LocalDate.of(2026, 12, 8));

        VoiceAnalysisWorkerService.Job job = service.claim(" macmini-1 ").orElseThrow();

        assertThat(repository.lastWorkerId).isEqualTo("macmini-1");
        assertThat(repository.lastLease).isEqualTo(Duration.ofMinutes(45));
        assertThat(repository.lastMaxAttempts).isEqualTo(4);
        assertThat(storage.signedPaths).containsExactly(PATH);
        assertThat(storage.lastTtl).isEqualTo(Duration.ofMinutes(7));
        assertThat(job.audioUrl()).isEqualTo(URI.create("https://storage.example/" + PATH));
        assertThat(job.attempt()).isEqualTo(1);
        assertThat(job.department()).isEqualTo("신경과");
    }

    @Test
    void claimWithNothingWaitingTouchesNoStorage() {
        assertThat(service.claim(null)).isEmpty();
        assertThat(storage.signedPaths).isEmpty();
    }

    @Test
    void jobGoesBackToTheQueueWhenTheRecordingAddressCannotBeMade() {
        repository.next = new VoiceAnalysisJobRepository.ClaimedJob(JOB_ID, 1, PATH, null, null, null);
        storage.signFailure = VoiceAnalysisException.storageUnavailable();

        assertThatThrownBy(() -> service.claim("macmini-1"))
                .isInstanceOf(VoiceAnalysisException.class)
                .extracting(exception -> ((VoiceAnalysisException) exception).error())
                .isEqualTo("voice_recording_storage_unavailable");

        assertThat(repository.failures).containsExactly("audio_url_unavailable retryable=true attempt=1");
    }

    @Test
    void completedJobStoresTheResultAndDeletesTheRecording() throws Exception {
        repository.settlement = new VoiceAnalysisJobRepository.Settlement(
                VoiceAnalysisJobRepository.Outcome.ACCEPTED, true, PATH);

        service.complete(JOB_ID, 2, result());

        assertThat(repository.lastAttempt).isEqualTo(2);
        assertThat(MAPPER.readTree(repository.lastResultJson).path("report_draft").path("medication_notes").asText())
                .isEqualTo("3일 약");
        assertThat(storage.deletedPaths).containsExactly(PATH);
    }

    @Test
    void resultStillCountsWhenTheRecordingCannotBeDeleted() throws Exception {
        repository.settlement = new VoiceAnalysisJobRepository.Settlement(
                VoiceAnalysisJobRepository.Outcome.ACCEPTED, true, PATH);
        storage.deleteFailure = VoiceAnalysisException.storageUnavailable();

        service.complete(JOB_ID, 1, result());

        assertThat(repository.lastResultJson).isNotNull();
    }

    @Test
    void lateOrUnknownResultIsRefusedAndTheRecordingIsKept() throws Exception {
        repository.settlement = VoiceAnalysisJobRepository.Settlement.notOwned();
        assertThatThrownBy(() -> service.complete(JOB_ID, 1, result()))
                .extracting(exception -> ((VoiceAnalysisException) exception).error())
                .isEqualTo("voice_analysis_job_not_owned");

        repository.settlement = VoiceAnalysisJobRepository.Settlement.notFound();
        assertThatThrownBy(() -> service.complete(JOB_ID, 1, result()))
                .extracting(exception -> ((VoiceAnalysisException) exception).error())
                .isEqualTo("voice_analysis_job_not_found");

        assertThat(storage.deletedPaths).isEmpty();
    }

    @Test
    void resultWithMissingPartsNeverReachesTheDatabase() throws Exception {
        for (String broken : List.of(
                "\"text\"",
                "{}",
                "{\"report_draft\": {}, \"speakers\": [], \"transcript\": []}",
                "{\"report_draft\": [], \"speakers\": [], \"transcript\": [], \"meta\": {}}",
                "{\"report_draft\": {}, \"speakers\": {}, \"transcript\": [], \"meta\": {}}")) {
            JsonNode node = MAPPER.readTree(broken);
            assertThatThrownBy(() -> service.complete(JOB_ID, 1, node))
                    .extracting(exception -> ((VoiceAnalysisException) exception).error())
                    .isEqualTo("invalid_voice_analysis_request");
        }
        assertThatThrownBy(() -> service.complete(JOB_ID, 0, result()))
                .extracting(exception -> ((VoiceAnalysisException) exception).error())
                .isEqualTo("invalid_voice_analysis_request");

        assertThat(repository.lastResultJson).isNull();
    }

    @Test
    void oversizedResultIsRefused() {
        JsonNode huge = MAPPER.createObjectNode()
                .put("padding", "가".repeat(1_500_001))
                .set("report_draft", MAPPER.createObjectNode());
        ((com.fasterxml.jackson.databind.node.ObjectNode) huge).set("meta", MAPPER.createObjectNode());
        ((com.fasterxml.jackson.databind.node.ObjectNode) huge).set("speakers", MAPPER.createArrayNode());
        ((com.fasterxml.jackson.databind.node.ObjectNode) huge).set("transcript", MAPPER.createArrayNode());

        assertThatThrownBy(() -> service.complete(JOB_ID, 1, huge))
                .extracting(exception -> ((VoiceAnalysisException) exception).error())
                .isEqualTo("invalid_voice_analysis_request");
        assertThat(repository.lastResultJson).isNull();
    }

    @Test
    void finalFailureDeletesTheRecordingButRetryKeepsIt() {
        repository.settlement = new VoiceAnalysisJobRepository.Settlement(
                VoiceAnalysisJobRepository.Outcome.ACCEPTED, false, PATH);
        service.fail(JOB_ID, 1, "audio_download_failed", true);
        assertThat(storage.deletedPaths).isEmpty();

        repository.settlement = new VoiceAnalysisJobRepository.Settlement(
                VoiceAnalysisJobRepository.Outcome.ACCEPTED, true, PATH);
        service.fail(JOB_ID, 2, "unreadable_audio", false);
        assertThat(storage.deletedPaths).containsExactly(PATH);
        assertThat(repository.failures).containsExactly(
                "audio_download_failed retryable=true attempt=1",
                "unreadable_audio retryable=false attempt=2");
    }

    @Test
    void failureCodeMustLookLikeACode() {
        for (String code : new String[] {null, "", "환자가 한 말", "Has Space", "a".repeat(65)}) {
            assertThatThrownBy(() -> service.fail(JOB_ID, 1, code, false))
                    .extracting(exception -> ((VoiceAnalysisException) exception).error())
                    .isEqualTo("invalid_voice_analysis_request");
        }
        assertThat(repository.failures).isEmpty();
    }

    private static JsonNode result() throws Exception {
        return MAPPER.readTree("""
                {"report_draft": {"medication_notes": "3일 약"}, "speakers": [],
                 "transcript": [], "meta": {"engine": "test"}}
                """);
    }

    private static final class FakeRepository implements VoiceAnalysisJobRepository {
        private ClaimedJob next;
        private Settlement settlement = Settlement.notFound();
        private String lastWorkerId;
        private Duration lastLease;
        private int lastMaxAttempts;
        private int lastAttempt;
        private String lastResultJson;
        private final List<String> failures = new ArrayList<>();

        @Override
        public Optional<ClaimedJob> claim(String workerId, Duration lease, int maxAttempts) {
            lastWorkerId = workerId;
            lastLease = lease;
            lastMaxAttempts = maxAttempts;
            return Optional.ofNullable(next);
        }

        @Override
        public Settlement complete(UUID jobId, int attempt, String resultJson) {
            if (settlement.outcome() == Outcome.ACCEPTED) {
                lastAttempt = attempt;
                lastResultJson = resultJson;
            }
            return settlement;
        }

        @Override
        public Settlement fail(UUID jobId, int attempt, String errorCode, boolean retryable, int maxAttempts) {
            failures.add(errorCode + " retryable=" + retryable + " attempt=" + attempt);
            return settlement;
        }
    }

    private static final class FakeStorage implements VoiceRecordingStorage {
        private final List<String> signedPaths = new ArrayList<>();
        private final List<String> deletedPaths = new ArrayList<>();
        private Duration lastTtl;
        private RuntimeException signFailure;
        private RuntimeException deleteFailure;

        @Override
        public UploadTarget createUploadUrl(String storagePath, String contentType, long maxBytes, Duration ttl) {
            throw new UnsupportedOperationException();
        }

        @Override
        public java.util.OptionalLong findSize(String storagePath) {
            throw new UnsupportedOperationException();
        }

        @Override
        public URI createDownloadUrl(String storagePath, Duration ttl) {
            if (signFailure != null) {
                throw signFailure;
            }
            signedPaths.add(storagePath);
            lastTtl = ttl;
            return URI.create("https://storage.example/" + storagePath);
        }

        @Override
        public void delete(String storagePath) {
            if (deleteFailure != null) {
                throw deleteFailure;
            }
            deletedPaths.add(storagePath);
        }
    }
}
