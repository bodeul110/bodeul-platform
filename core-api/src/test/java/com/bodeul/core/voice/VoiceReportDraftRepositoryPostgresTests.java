package com.bodeul.core.voice;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

import com.bodeul.core.voice.VoiceAnalysisJobRepository.ClaimedJob;
import com.bodeul.core.voice.VoiceAnalysisJobRepository.Outcome;
import com.bodeul.core.voice.VoiceReportDraftRepository.Draft;
import com.bodeul.core.voice.VoiceReportDraftRepository.NewDraft;
import com.bodeul.core.voice.VoiceReportDraftRepository.SessionAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** 매니저 쪽 초안 저장소를 전용 PostgreSQL DB에서 서버 권한(bodeul_core_runtime)으로 돌려 본다. */
@Tag("postgres-voice-analysis")
class VoiceReportDraftRepositoryPostgresTests {

    private static final String DATABASE = "bodeul_voice_analysis_test";
    private static final UUID PATIENT = UUID.fromString("a2800000-0000-0000-0000-000000000001");
    private static final UUID MANAGER = UUID.fromString("a2800000-0000-0000-0000-000000000002");
    private static final UUID APPOINTMENT = UUID.fromString("a2800000-0000-0000-0000-000000000011");
    private static final UUID SESSION = UUID.fromString("a2800000-0000-0000-0000-000000000021");
    private static final String RESULT = """
            {"report_draft": {"medication_notes": "합성 문장"}, "speakers": [], "transcript": [], "meta": {}}
            """;

    private JdbcTemplate owner;
    private JdbcVoiceReportDraftRepository drafts;
    private JdbcVoiceAnalysisJobRepository jobs;
    private TransactionTemplate transaction;

    @BeforeEach
    void prepareIsolatedDatabase() {
        String url = System.getenv("VOICE_TEST_DB_URL");
        assertThat(url).matches("^jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]{1,5}/" + DATABASE + "$");
        owner = new JdbcTemplate(dataSource(null));
        assertThat(owner.queryForObject("select current_database()", String.class)).isEqualTo(DATABASE);
        owner.execute("truncate bodeul.voice_report_drafts");
        owner.update("""
                insert into bodeul.app_users (id, firebase_uid, role) values
                (?, 'voice-test-patient', 'PATIENT'), (?, 'voice-test-manager', 'MANAGER')
                on conflict (id) do nothing
                """, PATIENT, MANAGER);
        owner.update("""
                insert into bodeul.appointment_requests (
                    id, firestore_id, patient_user_id, manager_user_id,
                    requester_user_id, requester_role, hospital_name, department_name,
                    appointment_at, appointment_at_epoch_millis, appointment_date_key,
                    mobility_support_code, trip_type_code, manager_gender_preference_code,
                    status, payment_method_code, coupon_code, payment_status_code, version, created_at
                ) values (
                    ?, 'voice-test-appointment', ?, ?, ?, 'PATIENT', '검증 병원', '내과',
                    now() + interval '1 day', (extract(epoch from now() + interval '1 day') * 1000)::bigint,
                    current_date::text, 'INDEPENDENT', 'ONE_WAY', 'ANY',
                    'MATCHED', 'CARD', 'NONE', 'PENDING', 1, now()
                ) on conflict (id) do nothing
                """, APPOINTMENT, PATIENT, MANAGER, PATIENT);
        owner.update("""
                insert into bodeul.companion_sessions (id, appointment_request_id, manager_user_id, current_status, version)
                values (?, ?, ?, 'READY', 0)
                on conflict (id) do nothing
                """, SESSION, APPOINTMENT, MANAGER);
        DriverManagerDataSource runtime = dataSource("bodeul_core_runtime");
        NamedParameterJdbcTemplate template = new NamedParameterJdbcTemplate(runtime);
        drafts = new JdbcVoiceReportDraftRepository(template);
        jobs = new JdbcVoiceAnalysisJobRepository(template);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(runtime));
        transaction.setTimeout(15);
    }

    @Test
    void sessionLookupTellsWhoIsAssignedAndWhichDepartment() {
        SessionAccess access = drafts.findSession(SESSION).orElseThrow();
        assertThat(access.managerUserId()).isEqualTo(MANAGER);
        assertThat(access.currentStatus()).isEqualTo("READY");
        assertThat(access.stepCode()).isNull();
        assertThat(access.departmentName()).isEqualTo("내과");
        assertThat(drafts.findSession(UUID.randomUUID())).isEmpty();
    }

    @Test
    void orphanedRecordingsAreNotReassignedOrProcessed() {
        UUID request = UUID.randomUUID();
        Draft draft = create(newDraft(request, null, null, null));
        owner.update("update bodeul.voice_report_drafts set requested_by_user_id = null, "
                + "status = 'QUEUED', queued_at = now() where id = ?", draft.id());
        assertThat(drafts.find(SESSION, draft.id())).isEmpty();
        assertThat(drafts.findRecent(SESSION, 10)).isEmpty();
        assertThat(drafts.findByClientRequest(SESSION, request)).isEmpty();
        assertThat(claim()).isEmpty();
    }

    @Test
    void sameRequestCreatesOneDraftAndOptionalParametersMayBeMissing() {
        NewDraft first = newDraft(UUID.randomUUID(), null, null, null);
        Draft created = create(first);
        Draft repeated = create(new NewDraft(
                UUID.randomUUID(), SESSION, MANAGER, first.clientRequestId(),
                "voice-report-drafts/other.wav", "audio/wav", 5L, "신경과", 3, LocalDate.parse("2026-12-01"),
                Duration.ofHours(1)));

        assertThat(created.id()).isEqualTo(first.id());
        assertThat(created.status()).isEqualTo("UPLOADING");
        assertThat(created.expired()).isFalse();
        assertThat(created.audioSizeBytes()).isEqualTo(1_048_576L);
        assertThat(Duration.between(created.createdAt(), created.expiresAt())).isEqualTo(Duration.ofHours(24));
        assertThat(repeated.id()).isEqualTo(first.id());
        assertThat(repeated.audioContentType()).isEqualTo("audio/mp4");
        assertThat(owner.queryForObject("select count(*) from bodeul.voice_report_drafts", Integer.class)).isEqualTo(1);
        assertThat(owner.queryForObject("""
                select department is null and speakers is null and consult_date is null and requested_by_user_id = ?
                  from bodeul.voice_report_drafts where id = ?
                """, Boolean.class, MANAGER, first.id())).isTrue();
        assertThat(drafts.findByClientRequest(SESSION, first.clientRequestId())).map(Draft::id).contains(first.id());
        assertThat(drafts.countCreatedWithinLastDay(SESSION)).isEqualTo(1);
    }

    @Test
    void uploadedDraftMovesToTheQueueOnceAndTheWorkerReceivesItsParameters() {
        NewDraft draft = newDraft(UUID.randomUUID(), "내과", 2, LocalDate.parse("2026-12-08"));
        create(draft);
        assertThat(claim()).isEmpty();

        assertThat(queue(draft.id(), 2_048L)).isTrue();
        assertThat(queue(draft.id(), 4_096L)).isFalse();
        assertThat(queue(UUID.randomUUID(), 1L)).isFalse();

        ClaimedJob job = claim().orElseThrow();
        assertThat(job.id()).isEqualTo(draft.id());
        assertThat(job.audioStoragePath()).isEqualTo(draft.audioStoragePath());
        assertThat(job.department()).isEqualTo("내과");
        assertThat(job.speakers()).isEqualTo(2);
        assertThat(job.consultDate()).isEqualTo(LocalDate.parse("2026-12-08"));
        assertThat(find(draft.id()).audioSizeBytes()).isEqualTo(2_048L);
        assertThat(find(draft.id()).status()).isEqualTo("PROCESSING");
    }

    @Test
    void resultIsReadableOnlyWhileReadyAndWithinTheRetentionPeriod() {
        NewDraft draft = newDraft(UUID.randomUUID(), "내과", 2, null);
        create(draft);
        queue(draft.id(), 2_048L);
        ClaimedJob job = claim().orElseThrow();
        assertThat(find(draft.id()).resultJson()).isNull();
        transaction.executeWithoutResult(status -> jobs.complete(draft.id(), job.attempt(), RESULT));

        assertThat(find(draft.id()).status()).isEqualTo("READY");
        assertThat(find(draft.id()).resultJson()).contains("합성 문장");
        // 목록과 다른 세션 번호로는 원문이 나오지 않는다.
        assertThat(drafts.findRecent(SESSION, 10)).extracting(Draft::resultJson).containsOnlyNulls();
        assertThat(drafts.find(UUID.randomUUID(), draft.id())).isEmpty();

        owner.update("""
                update bodeul.voice_report_drafts
                   set created_at = now() - interval '25 hours', expires_at = now() - interval '1 hour'
                 where id = ?
                """, draft.id());
        Draft expired = find(draft.id());
        assertThat(expired.expired()).isTrue();
        assertThat(expired.resultJson()).isNull();
        assertThat(drafts.countCreatedWithinLastDay(SESSION)).isZero();
    }

    @Test
    void recentDraftsComeNewestFirst() {
        NewDraft older = newDraft(UUID.randomUUID(), null, null, null);
        NewDraft newer = newDraft(UUID.randomUUID(), null, null, null);
        create(older);
        create(newer);
        owner.update("""
                update bodeul.voice_report_drafts
                   set created_at = created_at - interval '5 minutes', expires_at = expires_at - interval '5 minutes'
                 where id = ?
                """, older.id());

        assertThat(drafts.findRecent(SESSION, 10)).extracting(Draft::id).containsExactly(newer.id(), older.id());
        assertThat(drafts.findRecent(SESSION, 1)).extracting(Draft::id).containsExactly(newer.id());
    }

    @Test
    void closingPurgesTheTranscriptAndALateWorkerResultIsRefused() {
        NewDraft ready = newDraft(UUID.randomUUID(), "내과", 2, null);
        create(ready);
        queue(ready.id(), 2_048L);
        int attempt = claim().orElseThrow().attempt();
        transaction.executeWithoutResult(status -> jobs.complete(ready.id(), attempt, RESULT));

        assertThat(close(ready.id(), "CONFIRMED", Set.of("UPLOADING"))).isEmpty();
        assertThat(close(ready.id(), "CONFIRMED", Set.of("READY"))).contains(ready.audioStoragePath());
        assertThat(close(ready.id(), "CONFIRMED", Set.of("READY"))).isEmpty();
        assertThat(owner.queryForObject("""
                select status = 'CONFIRMED' and result is null and purged_at is not null and finished_at is not null
                  from bodeul.voice_report_drafts where id = ?
                """, Boolean.class, ready.id())).isTrue();
        assertThat(find(ready.id()).resultJson()).isNull();

        NewDraft processing = newDraft(UUID.randomUUID(), "내과", 2, null);
        create(processing);
        queue(processing.id(), 2_048L);
        int processingAttempt = claim().orElseThrow().attempt();
        assertThat(close(processing.id(), "DISCARDED", Set.of("UPLOADING", "QUEUED", "PROCESSING", "READY", "FAILED")))
                .contains(processing.audioStoragePath());
        assertThat(transaction.execute(status -> jobs.complete(processing.id(), processingAttempt, RESULT)).outcome())
                .isEqualTo(Outcome.NOT_OWNED);
        assertThat(find(processing.id()).status()).isEqualTo("DISCARDED");
        assertThat(claim()).isEmpty();
    }

    private NewDraft newDraft(UUID clientRequestId, String department, Integer speakers, LocalDate consultDate) {
        UUID id = UUID.randomUUID();
        return new NewDraft(
                id, SESSION, MANAGER, clientRequestId,
                "voice-report-drafts/" + SESSION + "/" + id + ".m4a", "audio/mp4", 1_048_576L,
                department, speakers, consultDate, Duration.ofHours(24));
    }

    private Draft create(NewDraft draft) {
        return transaction.execute(status -> drafts.createOrGet(draft));
    }

    private boolean queue(UUID draftId, long sizeBytes) {
        return Boolean.TRUE.equals(transaction.execute(status -> drafts.markQueued(SESSION, draftId, sizeBytes)));
    }

    private Optional<String> close(UUID draftId, String outcome, Set<String> fromStatuses) {
        return transaction.execute(status -> drafts.close(SESSION, draftId, outcome, fromStatuses));
    }

    private Draft find(UUID draftId) {
        return drafts.find(SESSION, draftId).orElseThrow();
    }

    private Optional<ClaimedJob> claim() {
        return transaction.execute(status -> jobs.claim("macmini-1", Duration.ofMinutes(60), 3));
    }

    private DriverManagerDataSource dataSource(String role) {
        DriverManagerDataSource result = new DriverManagerDataSource(System.getenv("VOICE_TEST_DB_URL"),
                System.getenv().getOrDefault("VOICE_TEST_DB_USER", "postgres"),
                System.getenv("VOICE_TEST_DB_PASSWORD"));
        Properties properties = new Properties();
        properties.setProperty("ApplicationName", "voice-analysis-test");
        properties.setProperty("options", "-c statement_timeout=15000 -c lock_timeout=10000"
                + (role == null ? "" : " -c role=" + role));
        result.setConnectionProperties(properties);
        return result;
    }
}
