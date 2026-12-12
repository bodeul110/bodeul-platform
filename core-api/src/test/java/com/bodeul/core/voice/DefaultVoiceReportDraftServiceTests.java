package com.bodeul.core.voice;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.voice.VoiceReportDraftService.CreateCommand;
import com.bodeul.core.voice.VoiceReportDraftService.CreatedDraft;
import com.bodeul.core.voice.VoiceReportDraftService.DraftView;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DefaultVoiceReportDraftServiceTests {

    private static final Instant NOW = Instant.parse("2026-12-08T16:30:00Z");
    private static final UUID SESSION = UUID.fromString("ae9bcf19-58e4-4e61-8253-06913adbbeb9");
    private static final AppUser MANAGER = new AppUser(
            UUID.fromString("4b2e39de-12de-422c-b6a4-c57a805b1666"), "firebase-manager", AppUserRole.MANAGER);
    private static final AppUser OTHER_MANAGER = new AppUser(
            UUID.fromString("5b2e39de-12de-422c-b6a4-c57a805b1666"), "firebase-other", AppUserRole.MANAGER);
    private static final AppUser GUARDIAN = new AppUser(
            UUID.fromString("6b2e39de-12de-422c-b6a4-c57a805b1666"), "firebase-guardian", AppUserRole.GUARDIAN);
    private static final String RESULT = """
            {"report_draft": {"summary": "", "treatment_notes": "[00:10] 합성 진료 문장",
              "medication_notes": "", "medication_name": "", "medication_change_summary": "",
              "medication_schedule_note": "[00:20] 합성 복약 문장", "next_visit_at": "2026-12-15",
              "next_visit_note": "[00:30] 합성 예약 문장"},
             "report_summary": [
               {"kind": "duration", "label": "약", "value": "5일", "at_ms": 20000, "quote": "합성 복약 문장", "date": null},
               {"kind": "next_visit", "label": "다음 진료", "value": "12월 15일", "at_ms": 30000,
                "quote": "합성 예약 문장", "date": "2026-12-15"},
               {"kind": "how", "label": "", "value": "빈 앞말은 버린다", "at_ms": 0, "quote": ""}],
             "operations": {"counts": {}, "details": ["관리자만 보는 경고"]},
             "speakers": [{"role": "DOCTOR", "needs_review": false}, {"role": "PATIENT", "needs_review": false}],
             "transcript": [{"start_ms": 10000, "role": "DOCTOR", "text": "합성 진료 문장"},
                            {"start_ms": 12000, "role": "PATIENT", "text": ""}],
             "meta": {"engine": "test"}}
            """;

    private final FakeRepository repository = new FakeRepository();
    private final FakeStorage storage = new FakeStorage();
    private final VoiceAnalysisProperties properties = new VoiceAnalysisProperties();
    private final DefaultVoiceReportDraftService service = new DefaultVoiceReportDraftService(
            repository, storage, properties, new ObjectMapper(), Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void assignedManagerGetsADraftAndAnUploadAddressBoundToTheDeclaredFormat() {
        CreatedDraft created = service.create(MANAGER, SESSION, command(UUID.randomUUID()));

        assertThat(created.draft().status()).isEqualTo("UPLOADING");
        assertThat(created.draft().reportDraft()).isNull();
        assertThat(created.upload().method()).isEqualTo("PUT");
        assertThat(created.upload().headers()).containsEntry("Content-Type", "audio/mp4");
        assertThat(created.upload().expiresAt()).isEqualTo("2026-12-08T16:45:00Z");
        VoiceReportDraftRepository.NewDraft call = repository.created.getFirst();
        assertThat(call.audioStoragePath())
                .isEqualTo("voice-report-drafts/" + SESSION + "/" + created.draft().id() + ".m4a");
        assertThat(call.requestedByUserId()).isEqualTo(MANAGER.id());
        assertThat(call.department()).isEqualTo("내과");
        assertThat(call.speakers()).isEqualTo(2);
        // 날짜를 주지 않으면 한국 시간의 오늘이다. UTC 16:30 은 한국의 다음 날 01:30 이다.
        assertThat(call.consultDate()).isEqualTo(LocalDate.parse("2026-12-09"));
        assertThat(call.retention()).isEqualTo(Duration.ofHours(24));
        assertThat(storage.uploadRequests).containsExactly(
                call.audioStoragePath() + "|audio/mp4|1048576|PT15M");
    }

    @Test
    void repeatingTheSameRequestReturnsTheSameDraftInsteadOfMakingAnother() {
        UUID clientRequestId = UUID.randomUUID();
        CreatedDraft first = service.create(MANAGER, SESSION, command(clientRequestId));
        CreatedDraft second = service.create(MANAGER, SESSION, new CreateCommand(
                clientRequestId, "audio/wav", 5L, null, null));

        assertThat(second.draft().id()).isEqualTo(first.draft().id());
        assertThat(repository.created).hasSize(1);
        // 올리기 주소는 처음 정한 형식 그대로다.
        assertThat(second.upload().headers()).containsEntry("Content-Type", "audio/mp4");
    }

    @Test
    void onlyTheAssignedManagerCanTouchDrafts() {
        assertThatThrownBy(() -> service.create(GUARDIAN, SESSION, command(UUID.randomUUID())))
                .extracting(DefaultVoiceReportDraftServiceTests::error)
                .isEqualTo("voice_report_draft_manager_required");
        assertThatThrownBy(() -> service.create(OTHER_MANAGER, SESSION, command(UUID.randomUUID())))
                .extracting(DefaultVoiceReportDraftServiceTests::error)
                .isEqualTo("voice_report_draft_permission_denied");
        assertThatThrownBy(() -> service.create(MANAGER, UUID.randomUUID(), command(UUID.randomUUID())))
                .extracting(DefaultVoiceReportDraftServiceTests::error)
                .isEqualTo("voice_report_draft_session_not_found");
        UUID draftId = service.create(MANAGER, SESSION, command(UUID.randomUUID())).draft().id();
        assertThatThrownBy(() -> service.get(OTHER_MANAGER, SESSION, draftId))
                .extracting(DefaultVoiceReportDraftServiceTests::error)
                .isEqualTo("voice_report_draft_permission_denied");
        assertThatThrownBy(() -> service.list(GUARDIAN, SESSION))
                .extracting(DefaultVoiceReportDraftServiceTests::error)
                .isEqualTo("voice_report_draft_manager_required");
        assertThatThrownBy(() -> service.discard(OTHER_MANAGER, SESSION, draftId))
                .extracting(DefaultVoiceReportDraftServiceTests::error)
                .isEqualTo("voice_report_draft_permission_denied");
        assertThat(repository.created).hasSize(1);
        assertThat(storage.deleted).isEmpty();
    }

    @Test
    void badRecordingDescriptionsAreRefusedBeforeAnythingIsStored() {
        UUID id = UUID.randomUUID();
        List<CreateCommand> invalid = List.of(
                new CreateCommand(null, "audio/mp4", 10L, 2, null),
                new CreateCommand(id, "video/mp4", 10L, 2, null),
                new CreateCommand(id, null, 10L, 2, null),
                new CreateCommand(id, "audio/mp4", null, 2, null),
                new CreateCommand(id, "audio/mp4", 0L, 2, null),
                new CreateCommand(id, "audio/mp4", properties.getMaxAudioBytes() + 1, 2, null),
                new CreateCommand(id, "audio/mp4", 10L, 0, null),
                new CreateCommand(id, "audio/mp4", 10L, 7, null),
                new CreateCommand(id, "audio/mp4", 10L, 2, "12월 8일"));
        for (CreateCommand command : invalid) {
            assertThatThrownBy(() -> service.create(MANAGER, SESSION, command))
                    .extracting(DefaultVoiceReportDraftServiceTests::error)
                    .isEqualTo("invalid_voice_report_draft_request");
        }
        assertThatThrownBy(() -> service.create(MANAGER, SESSION, null))
                .extracting(DefaultVoiceReportDraftServiceTests::error)
                .isEqualTo("invalid_voice_report_draft_request");
        assertThat(repository.created).isEmpty();
        assertThat(storage.uploadRequests).isEmpty();
    }

    @Test
    void contentTypeParametersAndCaseAreIgnoredAndUnknownDepartmentLengthIsDropped() {
        repository.session = new VoiceReportDraftRepository.SessionAccess(
                MANAGER.id(), "IN_TREATMENT", "가".repeat(51), "CONSULTATION_SUPPORT", null);

        service.create(MANAGER, SESSION, new CreateCommand(
                UUID.randomUUID(), " Audio/MP4; codecs=mp4a ", 10L, null, "2026-12-01"));

        VoiceReportDraftRepository.NewDraft call = repository.created.getFirst();
        assertThat(call.audioContentType()).isEqualTo("audio/mp4");
        assertThat(call.department()).isNull();
        assertThat(call.speakers()).isNull();
        assertThat(call.consultDate()).isEqualTo(LocalDate.parse("2026-12-01"));
    }

    @Test
    void canceledSessionAndDailyLimitStopNewDraftsButNotRetries() {
        UUID clientRequestId = UUID.randomUUID();
        service.create(MANAGER, SESSION, command(clientRequestId));
        properties.setMaxDraftsPerSessionPerDay(1);

        assertThatThrownBy(() -> service.create(MANAGER, SESSION, command(UUID.randomUUID())))
                .extracting(DefaultVoiceReportDraftServiceTests::error)
                .isEqualTo("voice_report_draft_limit_exceeded");
        assertThat(storage.uploadRequests).hasSize(1);
        assertThat(service.create(MANAGER, SESSION, command(clientRequestId)).upload()).isNotNull();
        assertThat(storage.uploadRequests).hasSize(2);
        assertThat(repository.created).hasSize(1);

        properties.setMaxDraftsPerSessionPerDay(10);
        repository.session = new VoiceReportDraftRepository.SessionAccess(
                MANAGER.id(), "CANCELED", "내과", "CONSULTATION_SUPPORT", null);
        assertThatThrownBy(() -> service.create(MANAGER, SESSION, command(UUID.randomUUID())))
                .extracting(DefaultVoiceReportDraftServiceTests::error)
                .isEqualTo("voice_report_draft_state_conflict");
    }

    @Test
    void recordingIsBoundToTheConsultationAndReviewStopsAfterSuccessfulSubmission() {
        UUID request = UUID.randomUUID();
        UUID id = service.create(MANAGER, SESSION, command(request)).draft().id();
        repository.session = new VoiceReportDraftRepository.SessionAccess(
                MANAGER.id(), "IN_TREATMENT", "내과", "CONSULTATION_SUMMARY", null);
        assertThatThrownBy(() -> service.create(MANAGER, SESSION, command(request)))
                .extracting(DefaultVoiceReportDraftServiceTests::error)
                .isEqualTo("voice_report_draft_state_conflict");
        assertThatThrownBy(() -> service.queue(MANAGER, SESSION, id))
                .isInstanceOf(VoiceAnalysisException.class);
        repository.finish(id, "READY", "{}", null);
        repository.session = new VoiceReportDraftRepository.SessionAccess(
                MANAGER.id(), "COMPLETED", "내과", "MANAGER_JOURNAL", "FAILED");
        assertThat(service.get(MANAGER, SESSION, id).status()).isEqualTo("READY");
        repository.session = new VoiceReportDraftRepository.SessionAccess(
                MANAGER.id(), "COMPLETED", "내과", "MANAGER_JOURNAL", "READY");
        assertThatThrownBy(() -> service.get(MANAGER, SESSION, id))
                .isInstanceOf(VoiceAnalysisException.class);
        assertThatThrownBy(() -> service.list(MANAGER, SESSION)).isInstanceOf(VoiceAnalysisException.class);
        assertThat(service.confirm(MANAGER, SESSION, id).status()).isEqualTo("CONFIRMED");
    }

    @Test
    void queueNeedsTheRecordingToBeThereAndRecordsItsRealSize() {
        UUID draftId = service.create(MANAGER, SESSION, command(UUID.randomUUID())).draft().id();

        assertThatThrownBy(() -> service.queue(MANAGER, SESSION, draftId))
                .extracting(DefaultVoiceReportDraftServiceTests::error)
                .isEqualTo("voice_recording_not_uploaded");
        assertThat(repository.status(draftId)).isEqualTo("UPLOADING");

        storage.sizes.put(repository.path(draftId), 2_048L);
        assertThatThrownBy(() -> service.queue(MANAGER, SESSION, draftId))
                .isInstanceOf(VoiceAnalysisException.class);
        assertThat(repository.status(draftId)).isEqualTo("UPLOADING");
        storage.sizes.put(repository.path(draftId), 1_048_576L);
        assertThat(service.queue(MANAGER, SESSION, draftId).status()).isEqualTo("QUEUED");
        assertThat(repository.size(draftId)).isEqualTo(1_048_576L);
        // 같은 알림이 다시 와도 지금 상태를 돌려준다. 올리기 주소는 더 주지 않는다.
        assertThat(service.queue(MANAGER, SESSION, draftId).status()).isEqualTo("QUEUED");
        assertThat(service.create(MANAGER, SESSION, command(repository.clientRequestId(draftId))).upload()).isNull();
    }

    @Test
    void readyDraftComesBackInTheReportFormShapeWithItsTranscript() {
        UUID draftId = service.create(MANAGER, SESSION, command(UUID.randomUUID())).draft().id();
        repository.finish(draftId, "READY", RESULT, null);

        DraftView view = service.get(MANAGER, SESSION, draftId);

        assertThat(view.status()).isEqualTo("READY");
        assertThat(view.reportDraft().treatmentNotes()).isEqualTo("[00:10] 합성 진료 문장");
        assertThat(view.reportDraft().medicationScheduleNote()).isEqualTo("[00:20] 합성 복약 문장");
        assertThat(view.reportDraft().nextVisitAt()).isEqualTo("2026-12-15");
        assertThat(view.reportDraft().nextVisitNote()).isEqualTo("[00:30] 합성 예약 문장");
        assertThat(view.reportDraft().summary()).isEmpty();
        assertThat(view.speakerReviewNeeded()).isFalse();
        assertThat(view.reportSummary()).containsExactly(
                new VoiceReportDraftService.SummaryItemView("duration", "약", "5일", 20_000L, "합성 복약 문장", null),
                new VoiceReportDraftService.SummaryItemView(
                        "next_visit", "다음 진료", "12월 15일", 30_000L, "합성 예약 문장", "2026-12-15"));
        assertThat(view.transcript()).containsExactly(
                new VoiceReportDraftService.TranscriptLineView(10_000L, "DOCTOR", "합성 진료 문장"));
        // 목록에는 내용과 대화록을 싣지 않는다.
        DraftView listed = service.list(MANAGER, SESSION).getFirst();
        assertThat(listed.id()).isEqualTo(draftId);
        assertThat(listed.reportDraft()).isNull();
        assertThat(listed.reportSummary()).isNull();
        assertThat(listed.transcript()).isNull();
    }

    @Test
    void draftWithoutARecognisedDoctorIsFlaggedForCarefulReview() {
        UUID draftId = service.create(MANAGER, SESSION, command(UUID.randomUUID())).draft().id();
        repository.finish(draftId, "READY", """
                {"report_draft": {"next_visit_at": null}, "speakers": [{"role": "UNKNOWN", "needs_review": false}],
                 "transcript": [], "meta": {}}
                """, null);

        DraftView view = service.get(MANAGER, SESSION, draftId);

        assertThat(view.speakerReviewNeeded()).isTrue();
        assertThat(view.reportDraft().nextVisitAt()).isNull();
        assertThat(view.reportDraft().treatmentNotes()).isEmpty();
    }

    @Test
    void draftMadeBySplittingSentencesIsFlaggedEvenWithADoctor() {
        // 화자분리가 실패해 문장마다 역할을 다시 가른 녹음. 의사가 있어도 다른 사람 말이 섞였을 수 있다.
        UUID draftId = service.create(MANAGER, SESSION, command(UUID.randomUUID())).draft().id();
        repository.finish(draftId, "READY", """
                {"report_draft": {}, "speakers": [{"role": "DOCTOR", "needs_review": false}],
                 "operations": {"counts": {"doctor_not_found": 1}}, "transcript": [], "meta": {}}
                """, null);

        DraftView view = service.get(MANAGER, SESSION, draftId);

        assertThat(view.speakerReviewNeeded()).isTrue();
        assertThat(view.reportSummary()).isEmpty();
    }

    @Test
    void failedAndExpiredDraftsShowTheirStateWithoutContent() {
        UUID failed = service.create(MANAGER, SESSION, command(UUID.randomUUID())).draft().id();
        repository.finish(failed, "FAILED", null, "no_speech");
        UUID expired = service.create(MANAGER, SESSION, command(UUID.randomUUID())).draft().id();
        repository.finish(expired, "READY", RESULT, null);
        repository.expire(expired);

        assertThat(service.get(MANAGER, SESSION, failed).errorCode()).isEqualTo("no_speech");
        DraftView view = service.get(MANAGER, SESSION, expired);
        assertThat(view.status()).isEqualTo("EXPIRED");
        assertThat(view.reportDraft()).isNull();
        assertThat(view.transcript()).isNull();
        assertThatThrownBy(() -> service.confirm(MANAGER, SESSION, expired))
                .extracting(DefaultVoiceReportDraftServiceTests::error)
                .isEqualTo("voice_report_draft_state_conflict");
        assertThatThrownBy(() -> service.get(MANAGER, SESSION, UUID.randomUUID()))
                .extracting(DefaultVoiceReportDraftServiceTests::error)
                .isEqualTo("voice_report_draft_not_found");
    }

    @Test
    void confirmingClosesAReadyDraftOnceAndRemovesTheRecording() {
        UUID draftId = service.create(MANAGER, SESSION, command(UUID.randomUUID())).draft().id();
        assertThatThrownBy(() -> service.confirm(MANAGER, SESSION, draftId))
                .extracting(DefaultVoiceReportDraftServiceTests::error)
                .isEqualTo("voice_report_draft_state_conflict");
        repository.finish(draftId, "READY", RESULT, null);

        assertThatThrownBy(() -> service.confirm(MANAGER, SESSION, draftId))
                .extracting(DefaultVoiceReportDraftServiceTests::error)
                .isEqualTo("voice_report_draft_state_conflict");
        assertThat(repository.result(draftId)).isNotNull();
        repository.session = new VoiceReportDraftRepository.SessionAccess(
                MANAGER.id(), "COMPLETED", "내과", "MANAGER_JOURNAL", "READY");
        assertThat(service.confirm(MANAGER, SESSION, draftId).status()).isEqualTo("CONFIRMED");
        assertThat(repository.result(draftId)).isNull();
        assertThat(storage.deleted).containsExactly(repository.path(draftId));
        assertThat(service.confirm(MANAGER, SESSION, draftId).status()).isEqualTo("CONFIRMED");
        assertThat(storage.deleted).hasSize(1);
        assertThatThrownBy(() -> service.get(MANAGER, SESSION, draftId))
                .isInstanceOf(VoiceAnalysisException.class);
        assertThatThrownBy(() -> service.discard(MANAGER, SESSION, draftId))
                .extracting(DefaultVoiceReportDraftServiceTests::error)
                .isEqualTo("voice_report_draft_state_conflict");
    }

    @Test
    void discardingWorksAtAnyOpenStageEvenWhenTheRecordingCannotBeRemoved() {
        UUID draftId = service.create(MANAGER, SESSION, command(UUID.randomUUID())).draft().id();
        storage.failDelete = true;

        assertThat(service.discard(MANAGER, SESSION, draftId).status()).isEqualTo("DISCARDED");
        assertThat(service.discard(MANAGER, SESSION, draftId).status()).isEqualTo("DISCARDED");
        assertThat(service.queue(MANAGER, SESSION, draftId).status()).isEqualTo("DISCARDED");
        assertThat(repository.status(draftId)).isEqualTo("DISCARDED");
    }

    private static CreateCommand command(UUID clientRequestId) {
        return new CreateCommand(clientRequestId, "audio/mp4", 1_048_576L, 2, null);
    }

    private static String error(Throwable throwable) {
        return ((VoiceAnalysisException) throwable).error();
    }

    private static final class Row {
        private final VoiceReportDraftRepository.NewDraft draft;
        private String status = "UPLOADING";
        private long size;
        private String result;
        private String errorCode;
        private boolean expired;

        private Row(VoiceReportDraftRepository.NewDraft draft) {
            this.draft = draft;
            this.size = draft.audioSizeBytes();
        }
    }

    private static final class FakeRepository implements VoiceReportDraftRepository {
        private SessionAccess session = new SessionAccess(
                MANAGER.id(), "IN_TREATMENT", " 내과 ", "CONSULTATION_SUPPORT", null);
        private final Map<UUID, Row> rows = new LinkedHashMap<>();
        private final List<NewDraft> created = new ArrayList<>();

        @Override
        public Optional<SessionAccess> findSession(UUID sessionId) {
            return SESSION.equals(sessionId) ? Optional.of(session) : Optional.empty();
        }

        @Override
        public Draft createOrGet(NewDraft draft, int dailyLimit) {
            Optional<Draft> existing = rows.values().stream()
                    .filter(row -> row.draft.sessionId().equals(draft.sessionId()))
                    .filter(row -> row.draft.clientRequestId().equals(draft.clientRequestId()))
                    .map(row -> toDraft(row, false))
                    .findFirst();
            if (existing.isPresent()) {
                return existing.get();
            }
            long count = rows.values().stream()
                    .filter(row -> row.draft.sessionId().equals(draft.sessionId()))
                    .count();
            if (count >= dailyLimit) {
                throw VoiceAnalysisException.draftLimitExceeded();
            }
            Row row = new Row(draft);
            rows.put(draft.id(), row);
            created.add(draft);
            return toDraft(row, false);
        }

        @Override
        public Optional<Draft> find(UUID sessionId, UUID draftId) {
            return Optional.ofNullable(rows.get(draftId)).map(row -> toDraft(row, true));
        }

        @Override
        public List<Draft> findRecent(UUID sessionId, int limit) {
            return rows.values().stream().map(row -> toDraft(row, false)).toList();
        }

        @Override
        public boolean markQueued(UUID sessionId, UUID draftId, long audioSizeBytes) {
            Row row = rows.get(draftId);
            if (row == null || !"UPLOADING".equals(row.status)) {
                return false;
            }
            row.status = "QUEUED";
            row.size = audioSizeBytes;
            return true;
        }

        @Override
        public Optional<String> close(UUID sessionId, UUID draftId, String outcome, Collection<String> fromStatuses) {
            Row row = rows.get(draftId);
            if (row == null || !fromStatuses.contains(row.status)) {
                return Optional.empty();
            }
            row.status = outcome;
            row.result = null;
            return Optional.of(row.draft.audioStoragePath());
        }

        void finish(UUID draftId, String status, String result, String errorCode) {
            Row row = rows.get(draftId);
            row.status = status;
            row.result = result;
            row.errorCode = errorCode;
        }

        void expire(UUID draftId) {
            rows.get(draftId).expired = true;
        }

        String status(UUID draftId) {
            return rows.get(draftId).status;
        }

        long size(UUID draftId) {
            return rows.get(draftId).size;
        }

        String result(UUID draftId) {
            return rows.get(draftId).result;
        }

        String path(UUID draftId) {
            return rows.get(draftId).draft.audioStoragePath();
        }

        UUID clientRequestId(UUID draftId) {
            return rows.get(draftId).draft.clientRequestId();
        }

        private Draft toDraft(Row row, boolean withResult) {
            return new Draft(
                    row.draft.id(),
                    row.draft.sessionId(),
                    row.status,
                    row.draft.audioStoragePath(),
                    row.draft.audioContentType(),
                    row.size,
                    row.errorCode,
                    NOW,
                    NOW.plus(row.draft.retention()),
                    row.expired,
                    withResult && "READY".equals(row.status) && !row.expired ? row.result : null);
        }
    }

    private static final class FakeStorage implements VoiceRecordingStorage {
        private final Map<String, Long> sizes = new LinkedHashMap<>();
        private final List<String> uploadRequests = new ArrayList<>();
        private final List<String> deleted = new ArrayList<>();
        private boolean failDelete;

        @Override
        public UploadTarget createUploadUrl(String storagePath, String contentType, long maxBytes, Duration ttl) {
            uploadRequests.add(storagePath + "|" + contentType + "|" + maxBytes + "|" + ttl);
            return new UploadTarget(
                    URI.create("https://storage.example/" + storagePath + "?signature=test"),
                    Map.of("Content-Type", contentType));
        }

        @Override
        public OptionalLong findSize(String storagePath) {
            Long size = sizes.get(storagePath);
            return size == null ? OptionalLong.empty() : OptionalLong.of(size);
        }

        @Override
        public URI createDownloadUrl(String storagePath, Duration ttl) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void delete(String storagePath) {
            if (failDelete) {
                throw VoiceAnalysisException.storageUnavailable();
            }
            deleted.add(storagePath);
        }
    }
}
