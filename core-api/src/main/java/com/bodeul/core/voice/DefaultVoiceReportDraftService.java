package com.bodeul.core.voice;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRepository;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.voice.VoiceReportDraftRepository.Draft;
import com.bodeul.core.voice.VoiceReportDraftRepository.NewDraft;
import com.bodeul.core.voice.VoiceReportDraftRepository.SessionAccess;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("database")
class DefaultVoiceReportDraftService implements VoiceReportDraftService {

    private static final Logger LOGGER = LoggerFactory.getLogger(DefaultVoiceReportDraftService.class);
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final int RECENT_LIMIT = 10;
    private static final int MAX_DEPARTMENT_LENGTH = 50;
    // 2~3분 진료의 요약본은 10~20항목이다. 넘치는 것은 받아 적기가 길게 깨진 녹음이다.
    private static final int MAX_SUMMARY_ITEMS = 100;
    /** 받는 녹음 형식과 저장할 때 붙이는 확장자. 분석기가 읽을 수 있는 것만 둔다. */
    private static final Map<String, String> EXTENSIONS = Map.of(
            "audio/mp4", "m4a",
            "audio/x-m4a", "m4a",
            "audio/aac", "aac",
            "audio/mpeg", "mp3",
            "audio/wav", "wav",
            "audio/x-wav", "wav",
            "audio/ogg", "ogg",
            "audio/webm", "webm",
            "audio/3gpp", "3gp",
            "audio/amr", "amr");
    private static final Set<String> DISCARDABLE = Set.of("UPLOADING", "QUEUED", "PROCESSING", "READY", "FAILED");
    private static final Set<String> CONFIRMABLE = Set.of("READY");
    private static final Set<String> CLOSED = Set.of("CONFIRMED", "DISCARDED");

    private final VoiceReportDraftRepository repository;
    private final VoiceRecordingStorage storage;
    private final VoiceAnalysisProperties properties;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Autowired
    DefaultVoiceReportDraftService(
            VoiceReportDraftRepository repository,
            VoiceRecordingStorage storage,
            VoiceAnalysisProperties properties,
            ObjectMapper objectMapper) {
        this(repository, storage, properties, objectMapper, Clock.systemUTC());
    }

    DefaultVoiceReportDraftService(
            VoiceReportDraftRepository repository,
            VoiceRecordingStorage storage,
            VoiceAnalysisProperties properties,
            ObjectMapper objectMapper,
            Clock clock) {
        this.repository = repository;
        this.storage = storage;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Override
    public CreatedDraft create(AppUserRepository.AppUser appUser, UUID sessionId, CreateCommand command) {
        requireManager(appUser);
        if (command == null || command.clientRequestId() == null) {
            throw VoiceAnalysisException.invalidDraftRequest("요청 재시도 식별자가 필요합니다.");
        }
        String contentType = normalizeContentType(command.contentType());
        String extension = EXTENSIONS.get(contentType);
        if (extension == null) {
            throw VoiceAnalysisException.invalidDraftRequest("지원하지 않는 녹음 형식입니다.");
        }
        long maxBytes = properties.getMaxAudioBytes();
        if (command.sizeBytes() == null || command.sizeBytes() <= 0L || command.sizeBytes() > maxBytes) {
            throw VoiceAnalysisException.invalidDraftRequest("녹음 파일 크기를 확인해 주세요.");
        }
        if (command.speakers() != null && (command.speakers() < 1 || command.speakers() > 6)) {
            throw VoiceAnalysisException.invalidDraftRequest("말한 사람 수는 1명에서 6명 사이여야 합니다.");
        }
        LocalDate consultDate = parseConsultDate(command.consultDate());
        SessionAccess session = requireRecordingSession(appUser, sessionId);

        Draft draft = repository.findByClientRequest(sessionId, command.clientRequestId()).orElse(null);
        if (draft == null) {
            if (repository.countCreatedWithinLastDay(sessionId) >= properties.getMaxDraftsPerSessionPerDay()) {
                throw VoiceAnalysisException.draftLimitExceeded();
            }
            UUID draftId = UUID.randomUUID();
            draft = repository.createOrGet(new NewDraft(
                    draftId,
                    sessionId,
                    appUser.id(),
                    command.clientRequestId(),
                    "voice-report-drafts/" + sessionId + "/" + draftId + "." + extension,
                    contentType,
                    command.sizeBytes(),
                    normalizeDepartment(session.departmentName()),
                    command.speakers(),
                    consultDate,
                    properties.getDraftRetention()));
            LOGGER.info("음성 리포트 초안 생성 draftId={} sessionId={}", draft.id(), sessionId);
        }

        UploadView upload = null;
        if ("UPLOADING".equals(draft.status()) && !draft.expired()) {
            // 올리기 주소는 처음 정한 형식에 묶는다. 다시 불러도 같은 자리에 같은 형식으로만 올릴 수 있다.
            VoiceRecordingStorage.UploadTarget target = storage.createUploadUrl(
                    draft.audioStoragePath(),
                    draft.audioContentType(),
                    draft.audioSizeBytes(),
                    properties.getUploadUrlTtl());
            upload = new UploadView(
                    target.url().toString(),
                    "PUT",
                    target.headers(),
                    clock.instant().plus(properties.getUploadUrlTtl()).toString());
        }
        return new CreatedDraft(toView(draft, false), upload);
    }

    @Override
    public DraftView queue(AppUserRepository.AppUser appUser, UUID sessionId, UUID draftId) {
        requireManager(appUser);
        requireRecordingSession(appUser, sessionId);
        Draft draft = requireDraft(sessionId, draftId);
        if (!"UPLOADING".equals(draft.status())) {
            // 이미 넘어간 초안이다. 같은 알림이 다시 와도 지금 상태를 돌려준다.
            return toView(draft, false);
        }
        if (draft.expired()) {
            throw VoiceAnalysisException.draftStateConflict("보관 기한이 지난 초안입니다. 녹음을 다시 올려 주세요.");
        }
        OptionalLong size = storage.findSize(draft.audioStoragePath());
        if (size.isEmpty() || size.getAsLong() <= 0L) {
            throw VoiceAnalysisException.recordingNotUploaded();
        }
        if (draft.audioSizeBytes() == null || size.getAsLong() != draft.audioSizeBytes()
                || size.getAsLong() > properties.getMaxAudioBytes()) {
            throw VoiceAnalysisException.invalidDraftRequest("저장된 녹음 크기가 요청과 다릅니다.");
        }
        if (!repository.markQueued(sessionId, draftId, size.getAsLong())) {
            return toView(requireDraft(sessionId, draftId), false);
        }
        LOGGER.info("음성 리포트 초안 분석 대기 draftId={} sessionId={}", draftId, sessionId);
        return toView(requireDraft(sessionId, draftId), false);
    }

    @Override
    public DraftView get(AppUserRepository.AppUser appUser, UUID sessionId, UUID draftId) {
        requireManager(appUser);
        requireReviewSession(appUser, sessionId);
        return toView(requireDraft(sessionId, draftId), true);
    }

    @Override
    public List<DraftView> list(AppUserRepository.AppUser appUser, UUID sessionId) {
        requireManager(appUser);
        requireReviewSession(appUser, sessionId);
        return repository.findRecent(sessionId, RECENT_LIMIT).stream()
                .map(draft -> toView(draft, false))
                .toList();
    }

    @Override
    public DraftView confirm(AppUserRepository.AppUser appUser, UUID sessionId, UUID draftId) {
        return close(appUser, sessionId, draftId, "CONFIRMED", CONFIRMABLE);
    }

    @Override
    public DraftView discard(AppUserRepository.AppUser appUser, UUID sessionId, UUID draftId) {
        return close(appUser, sessionId, draftId, "DISCARDED", DISCARDABLE);
    }

    private DraftView close(
            AppUserRepository.AppUser appUser,
            UUID sessionId,
            UUID draftId,
            String outcome,
            Set<String> fromStatuses) {
        requireManager(appUser);
        SessionAccess session = requireAssignedSession(appUser, sessionId);
        Draft draft = requireDraft(sessionId, draftId);
        if (outcome.equals(draft.status())) {
            return toView(draft, false);
        }
        if (CLOSED.contains(draft.status()) || !fromStatuses.contains(draft.status())
                || ("CONFIRMED".equals(outcome)
                    && (draft.expired() || !"READY".equals(session.reportStatus())))) {
            throw VoiceAnalysisException.draftStateConflict("지금 상태에서는 할 수 없는 요청입니다.");
        }
        String storagePath = repository.close(sessionId, draftId, outcome, fromStatuses)
                .orElseThrow(() -> VoiceAnalysisException.draftStateConflict(
                        "초안 상태가 방금 바뀌었습니다. 다시 확인해 주세요."));
        if (!storagePath.isEmpty()) {
            try {
                storage.delete(storagePath);
            } catch (RuntimeException exception) {
                // 초안은 이미 닫혔다. 남은 녹음은 저장소의 보관 기한 규칙이 지운다.
                LOGGER.warn("닫은 초안의 녹음을 지우지 못했습니다 draftId={}", draftId);
            }
        }
        LOGGER.info("음성 리포트 초안 종료 draftId={} sessionId={} outcome={}", draftId, sessionId, outcome);
        return toView(requireDraft(sessionId, draftId), false);
    }

    private void requireManager(AppUserRepository.AppUser appUser) {
        if (appUser == null || appUser.role() != AppUserRole.MANAGER) {
            throw VoiceAnalysisException.managerRequired();
        }
    }

    private void requireReviewSession(AppUserRepository.AppUser appUser, UUID sessionId) {
        SessionAccess session = requireAssignedSession(appUser, sessionId);
        if ("COMPLETED".equals(session.currentStatus())
                && !"PENDING".equals(session.reportStatus()) && !"FAILED".equals(session.reportStatus())) {
            throw VoiceAnalysisException.draftPermissionDenied();
        }
    }

    private SessionAccess requireRecordingSession(AppUserRepository.AppUser appUser, UUID sessionId) {
        SessionAccess session = requireAssignedSession(appUser, sessionId);
        if (!"CONSULTATION_SUPPORT".equals(session.stepCode())
                || Set.of("COMPLETED", "CARE_ENDED").contains(session.currentStatus())) {
            throw VoiceAnalysisException.draftStateConflict("진료 보조 단계에서만 녹음을 등록할 수 있습니다.");
        }
        return session;
    }

    private SessionAccess requireAssignedSession(AppUserRepository.AppUser appUser, UUID sessionId) {
        if (sessionId == null) {
            throw VoiceAnalysisException.sessionNotFound();
        }
        SessionAccess session = repository.findSession(sessionId)
                .orElseThrow(VoiceAnalysisException::sessionNotFound);
        if (!appUser.id().equals(session.managerUserId())) {
            throw VoiceAnalysisException.draftPermissionDenied();
        }
        if ("CANCELED".equals(session.currentStatus())) {
            throw VoiceAnalysisException.draftStateConflict("취소된 동행입니다.");
        }
        return session;
    }

    private Draft requireDraft(UUID sessionId, UUID draftId) {
        if (draftId == null) {
            throw VoiceAnalysisException.draftNotFound();
        }
        return repository.find(sessionId, draftId).orElseThrow(VoiceAnalysisException::draftNotFound);
    }

    private LocalDate parseConsultDate(String value) {
        if (value == null || value.isBlank()) {
            // 녹음은 진료 자리에서 올린다. 날짜를 주지 않으면 오늘(한국 시간)로 본다.
            return LocalDate.ofInstant(clock.instant(), SEOUL);
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (DateTimeParseException exception) {
            throw VoiceAnalysisException.invalidDraftRequest("진료 날짜는 YYYY-MM-DD 형식이어야 합니다.");
        }
    }

    private static String normalizeContentType(String value) {
        if (value == null) {
            return "";
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        int parameters = normalized.indexOf(';');
        return parameters < 0 ? normalized : normalized.substring(0, parameters).trim();
    }

    private static String normalizeDepartment(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim();
        return normalized.isEmpty() || normalized.length() > MAX_DEPARTMENT_LENGTH ? null : normalized;
    }

    private DraftView toView(Draft draft, boolean withContent) {
        String status = draft.expired() && !CLOSED.contains(draft.status()) ? "EXPIRED" : draft.status();
        ReportDraftView reportDraft = null;
        List<SummaryItemView> reportSummary = null;
        Boolean speakerReviewNeeded = null;
        List<TranscriptLineView> transcript = null;
        if (withContent && "READY".equals(status) && draft.resultJson() != null) {
            JsonNode result = readResult(draft);
            if (result != null) {
                reportDraft = toReportDraft(result.path("report_draft"));
                reportSummary = toSummary(result.path("report_summary"));
                speakerReviewNeeded = needsSpeakerReview(result.path("speakers"))
                        || fellBackToSentences(result.path("operations").path("counts"));
                transcript = toTranscript(result.path("transcript"));
            }
        }
        return new DraftView(
                draft.id(),
                draft.sessionId(),
                status,
                draft.errorCode(),
                format(draft.createdAt()),
                format(draft.expiresAt()),
                reportDraft,
                reportSummary,
                speakerReviewNeeded,
                transcript);
    }

    private JsonNode readResult(Draft draft) {
        try {
            return objectMapper.readTree(draft.resultJson());
        } catch (JsonProcessingException exception) {
            // 받을 때 모양을 확인하므로 일어나지 않아야 한다. 내용은 로그에 싣지 않는다.
            LOGGER.error("음성 리포트 초안 결과를 읽지 못했습니다 draftId={}", draft.id());
            return null;
        }
    }

    private static ReportDraftView toReportDraft(JsonNode node) {
        return new ReportDraftView(
                text(node, "summary"),
                text(node, "treatment_notes"),
                text(node, "medication_notes"),
                text(node, "medication_name"),
                text(node, "medication_change_summary"),
                text(node, "medication_schedule_note"),
                node.path("next_visit_at").isTextual() ? node.path("next_visit_at").asText() : null,
                text(node, "next_visit_note"));
    }

    private static boolean needsSpeakerReview(JsonNode speakers) {
        if (!speakers.isArray() || speakers.isEmpty()) {
            return true;
        }
        boolean doctorFound = false;
        for (JsonNode speaker : speakers) {
            if (speaker.path("needs_review").asBoolean(false)) {
                return true;
            }
            doctorFound = doctorFound || "DOCTOR".equals(speaker.path("role").asText());
        }
        // 의사를 가려내지 못하면 초안의 칸이 전부 빈다.
        return !doctorFound;
    }

    /**
     * 화자분리가 실패해 분석이 문장마다 역할을 다시 가른 녹음. 의사가 있는 것으로 나와도
     * 다른 사람 말이 의사 말로 섞였을 수 있다. 운영 지표의 종류 이름으로 알아본다.
     */
    private static boolean fellBackToSentences(JsonNode counts) {
        return counts.path("doctor_not_found").asInt(0) > 0
                || counts.path("diarization_collapsed").asInt(0) > 0;
    }

    private static List<SummaryItemView> toSummary(JsonNode items) {
        List<SummaryItemView> summary = new ArrayList<>();
        if (items.isArray()) {
            for (JsonNode item : items) {
                String kind = text(item, "kind");
                String label = text(item, "label");
                String value = text(item, "value");
                if (kind.isEmpty() || label.isEmpty() || value.isEmpty()) {
                    continue;
                }
                summary.add(new SummaryItemView(
                        kind,
                        label,
                        value,
                        item.path("at_ms").asLong(0L),
                        text(item, "quote"),
                        item.path("date").isTextual() ? item.path("date").asText() : null));
                if (summary.size() == MAX_SUMMARY_ITEMS) {
                    break;
                }
            }
        }
        return List.copyOf(summary);
    }

    private static List<TranscriptLineView> toTranscript(JsonNode lines) {
        List<TranscriptLineView> transcript = new ArrayList<>();
        if (lines.isArray()) {
            for (JsonNode line : lines) {
                String text = text(line, "text");
                if (!text.isEmpty()) {
                    transcript.add(new TranscriptLineView(
                            line.path("start_ms").asLong(0L),
                            line.path("role").isTextual() ? line.path("role").asText() : "UNKNOWN",
                            text));
                }
            }
        }
        return List.copyOf(transcript);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isTextual() ? value.asText() : "";
    }

    private static String format(Instant instant) {
        return instant == null ? null : instant.toString();
    }
}
