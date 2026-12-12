package com.bodeul.core.voice;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.bodeul.core.voice.VoiceAnalysisJobRepository.ClaimedJob;
import com.bodeul.core.voice.VoiceAnalysisJobRepository.Outcome;
import com.bodeul.core.voice.VoiceAnalysisJobRepository.Settlement;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 공개 환경에 연결하지 않고 전용 PostgreSQL DB에서만 돈다. 녹음과 대화 내용은 합성 값이다. */
@Tag("postgres-voice-analysis")
class VoiceReportDraftPostgresTests {

    private static final String DATABASE = "bodeul_voice_analysis_test";
    private static final UUID PATIENT = UUID.fromString("a2800000-0000-0000-0000-000000000001");
    private static final UUID MANAGER = UUID.fromString("a2800000-0000-0000-0000-000000000002");
    private static final UUID APPOINTMENT = UUID.fromString("a2800000-0000-0000-0000-000000000011");
    private static final UUID SESSION = UUID.fromString("a2800000-0000-0000-0000-000000000021");
    private static final Duration LEASE = Duration.ofMinutes(60);
    private static final int MAX_ATTEMPTS = 3;
    private static final String RESULT = """
            {"report_draft": {"medication_notes": "합성 문장"}, "speakers": [], "transcript": [], "meta": {}}
            """;

    private JdbcTemplate owner;
    private JdbcTemplate runtime;
    private JdbcVoiceAnalysisJobRepository repository;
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
        DriverManagerDataSource runtimeDataSource = dataSource("bodeul_core_runtime");
        runtime = new JdbcTemplate(runtimeDataSource);
        repository = new JdbcVoiceAnalysisJobRepository(new NamedParameterJdbcTemplate(runtimeDataSource));
        transaction = new TransactionTemplate(new DataSourceTransactionManager(runtimeDataSource));
        transaction.setTimeout(15);
    }

    @Test
    void nothingIsHandedOutWhileNothingWaits() {
        assertThat(claim()).isEmpty();
        queue("UPLOADING", "voice-report-drafts/uploading.m4a");
        assertThat(claim()).isEmpty();
    }

    @Test
    void waitingJobIsHandedOutOnceWithItsParameters() {
        UUID id = queue("QUEUED", "voice-report-drafts/a.m4a");

        ClaimedJob job = claim().orElseThrow();

        assertThat(job.id()).isEqualTo(id);
        assertThat(job.attempt()).isEqualTo(1);
        assertThat(job.audioStoragePath()).isEqualTo("voice-report-drafts/a.m4a");
        assertThat(job.department()).isEqualTo("내과");
        assertThat(job.speakers()).isEqualTo(2);
        assertThat(job.consultDate()).isNotNull();
        assertThat(status(id)).isEqualTo("PROCESSING");
        assertThat(owner.queryForObject("""
                select claimed_by = 'macmini-1' and lease_expires_at > now() + interval '59 minutes'
                   and lease_expires_at <= now() + interval '60 minutes'
                  from bodeul.voice_report_drafts where id = ?
                """, Boolean.class, id)).isTrue();
        assertThat(claim()).isEmpty();
    }

    @Test
    void olderJobGoesFirst() {
        UUID newer = queue("QUEUED", "voice-report-drafts/newer.m4a");
        UUID older = queue("QUEUED", "voice-report-drafts/older.m4a");
        owner.update("update bodeul.voice_report_drafts set queued_at = now() - interval '5 minutes' where id = ?", older);

        assertThat(claim().orElseThrow().id()).isEqualTo(older);
        assertThat(claim().orElseThrow().id()).isEqualTo(newer);
    }

    @Test
    void twoWorkersAskingAtOnceNeverGetTheSameJob() throws Exception {
        queue("QUEUED", "voice-report-drafts/one.m4a");
        queue("QUEUED", "voice-report-drafts/two.m4a");
        CountDownLatch firstHoldsItsJob = new CountDownLatch(1);
        CountDownLatch secondIsDone = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            // 첫 작업기는 일감을 잡은 채 트랜잭션을 닫지 않는다. 둘째는 기다리지 않고 다른 일감을 받아야 한다.
            Future<Optional<ClaimedJob>> first = executor.submit(() -> transaction.execute(status -> {
                Optional<ClaimedJob> job = repository.claim("worker-1", LEASE, MAX_ATTEMPTS);
                firstHoldsItsJob.countDown();
                await(secondIsDone);
                return job;
            }));
            assertThat(firstHoldsItsJob.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Optional<ClaimedJob>> second = executor.submit(
                    () -> transaction.execute(status -> repository.claim("worker-2", LEASE, MAX_ATTEMPTS)));
            Optional<ClaimedJob> secondJob;
            try {
                secondJob = second.get(10, TimeUnit.SECONDS);
            } finally {
                secondIsDone.countDown();
            }
            Optional<ClaimedJob> firstJob = first.get(10, TimeUnit.SECONDS);

            assertThat(firstJob).isPresent();
            assertThat(secondJob).isPresent();
            assertThat(secondJob.get().id()).isNotEqualTo(firstJob.get().id());
        } finally {
            secondIsDone.countDown();
            executor.shutdownNow();
        }
        assertThat(claim()).isEmpty();
    }

    @Test
    void resultsAreNotStoredWhenTheRequesterLosesAccessDuringAnalysis() {
        UUID id = queue("QUEUED", "voice-report-drafts/test.m4a");
        ClaimedJob job = claim().orElseThrow();
        owner.update("update bodeul.voice_report_drafts set requested_by_user_id = null where id = ?", id);
        assertThat(complete(id, job.attempt()).outcome()).isEqualTo(Outcome.NOT_OWNED);
        assertThat(owner.queryForObject("select result from bodeul.voice_report_drafts where id = ?",
                String.class, id)).isNull();
    }

    @Test
    void resultIsStoredOnlyForTheAttemptThatWasHandedOut() {
        UUID id = queue("QUEUED", "voice-report-drafts/a.m4a");
        ClaimedJob job = claim().orElseThrow();

        assertThat(complete(id, job.attempt() + 1).outcome()).isEqualTo(Outcome.NOT_OWNED);
        assertThat(complete(UUID.randomUUID(), 1).outcome()).isEqualTo(Outcome.NOT_FOUND);
        assertThat(status(id)).isEqualTo("PROCESSING");

        Settlement accepted = complete(id, job.attempt());
        assertThat(accepted).isEqualTo(new Settlement(Outcome.ACCEPTED, true, "voice-report-drafts/a.m4a"));
        assertThat(status(id)).isEqualTo("READY");
        assertThat(owner.queryForObject("""
                select result #>> '{report_draft,medication_notes}' = '합성 문장'
                   and finished_at is not null and lease_expires_at is null and error_code is null
                  from bodeul.voice_report_drafts where id = ?
                """, Boolean.class, id)).isTrue();

        // 같은 결과가 한 번 더 와도 이미 끝난 일감은 다시 받지 않는다.
        assertThat(complete(id, job.attempt()).outcome()).isEqualTo(Outcome.NOT_OWNED);
        assertThat(fail(id, job.attempt(), "internal_error", true).outcome()).isEqualTo(Outcome.NOT_OWNED);
    }

    @Test
    void jobWhoseLeaseRanOutIsHandedOutAgainAndTheLateResultIsRefused() {
        UUID id = queue("QUEUED", "voice-report-drafts/a.m4a");
        ClaimedJob firstTry = claim().orElseThrow();
        expireLease(id);

        assertThat(complete(id, firstTry.attempt()).outcome()).isEqualTo(Outcome.NOT_OWNED);

        ClaimedJob secondTry = claim().orElseThrow();
        assertThat(secondTry.id()).isEqualTo(id);
        assertThat(secondTry.attempt()).isEqualTo(2);
        assertThat(complete(id, firstTry.attempt()).outcome()).isEqualTo(Outcome.NOT_OWNED);
        assertThat(complete(id, secondTry.attempt()).outcome()).isEqualTo(Outcome.ACCEPTED);
    }

    @Test
    void jobThatKeepsTimingOutEndsAsFailedInsteadOfLoopingForever() {
        UUID id = queue("QUEUED", "voice-report-drafts/a.m4a");
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            assertThat(claim().orElseThrow().attempt()).isEqualTo(attempt);
            expireLease(id);
        }

        assertThat(claim()).isEmpty();
        assertThat(status(id)).isEqualTo("FAILED");
        assertThat(owner.queryForObject(
                "select error_code from bodeul.voice_report_drafts where id = ?", String.class, id))
                .isEqualTo("lease_expired");
    }

    @Test
    void retryableFailureGoesBackToTheQueueUntilAttemptsRunOut() {
        UUID id = queue("QUEUED", "voice-report-drafts/a.m4a");
        for (int attempt = 1; attempt < MAX_ATTEMPTS; attempt++) {
            ClaimedJob job = claim().orElseThrow();
            assertThat(job.attempt()).isEqualTo(attempt);
            assertThat(fail(id, attempt, "audio_download_failed", true))
                    .isEqualTo(new Settlement(Outcome.ACCEPTED, false, "voice-report-drafts/a.m4a"));
            assertThat(status(id)).isEqualTo("QUEUED");
        }
        ClaimedJob lastTry = claim().orElseThrow();

        assertThat(fail(id, lastTry.attempt(), "audio_download_failed", true))
                .isEqualTo(new Settlement(Outcome.ACCEPTED, true, "voice-report-drafts/a.m4a"));
        assertThat(status(id)).isEqualTo("FAILED");
        assertThat(claim()).isEmpty();
    }

    @Test
    void permanentFailureEndsTheJobAtOnce() {
        UUID id = queue("QUEUED", "voice-report-drafts/a.m4a");
        ClaimedJob job = claim().orElseThrow();

        assertThat(fail(id, job.attempt() + 1, "no_speech", false).outcome()).isEqualTo(Outcome.NOT_OWNED);
        assertThat(fail(id, job.attempt(), "no_speech", false).finished()).isTrue();

        assertThat(owner.queryForObject("""
                select status = 'FAILED' and error_code = 'no_speech' and finished_at is not null
                   and result is null and lease_expires_at is null
                  from bodeul.voice_report_drafts where id = ?
                """, Boolean.class, id)).isTrue();
        assertThat(claim()).isEmpty();
    }

    @Test
    void expiredDraftsLoseTheirTranscriptAndExpiredJobsAreNotHandedOut() {
        UUID ready = queue("QUEUED", "voice-report-drafts/ready.m4a");
        assertThat(complete(ready, claim().orElseThrow().attempt()).outcome()).isEqualTo(Outcome.ACCEPTED);
        UUID waiting = queue("QUEUED", "voice-report-drafts/waiting.m4a");
        UUID fresh = queue("QUEUED", "voice-report-drafts/fresh.m4a");
        owner.update("""
                update bodeul.voice_report_drafts
                   set created_at = now() - interval '25 hours', expires_at = now() - interval '1 hour'
                 where id in (?, ?)
                """, ready, waiting);

        assertThat(claim().orElseThrow().id()).isEqualTo(fresh);

        assertThat(owner.queryForObject("""
                select status = 'READY' and result is null and purged_at is not null
                  from bodeul.voice_report_drafts where id = ?
                """, Boolean.class, ready)).isTrue();
        assertThat(owner.queryForObject("""
                select status = 'FAILED' and error_code = 'expired' and purged_at is not null
                  from bodeul.voice_report_drafts where id = ?
                """, Boolean.class, waiting)).isTrue();
        assertThat(owner.queryForObject("""
                select purged_at is null from bodeul.voice_report_drafts where id = ?
                """, Boolean.class, fresh)).isTrue();
    }

    @Test
    void transcriptCannotBeKeptOutsideAReadyDraftOrBeyondOneDay() {
        UUID id = queue("QUEUED", "voice-report-drafts/a.m4a");

        assertThatThrownBy(() -> runtime.update(
                "update bodeul.voice_report_drafts set result = cast(? as jsonb) where id = ?", RESULT, id))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> runtime.update(
                "update bodeul.voice_report_drafts set expires_at = created_at + interval '25 hours' where id = ?", id))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> runtime.update(
                "update bodeul.voice_report_drafts set status = 'PROCESSING' where id = ?", id))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> runtime.update("""
                insert into bodeul.voice_report_drafts (
                    companion_session_id, client_request_id, status, audio_storage_path, expires_at)
                select companion_session_id, client_request_id, 'UPLOADING', 'voice-report-drafts/again.m4a',
                       now() + interval '1 hour'
                  from bodeul.voice_report_drafts where id = ?
                """, id))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void coreRuntimeCannotDeleteDrafts() {
        UUID id = queue("QUEUED", "voice-report-drafts/a.m4a");

        assertThatThrownBy(() -> runtime.update("delete from bodeul.voice_report_drafts where id = ?", id))
                .isInstanceOf(DataAccessException.class)
                .rootCause()
                .hasMessageContaining("permission denied");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "anon", "authenticated", "service_role", "bodeul_admin_runtime", "bodeul_retention_runtime"})
    void noOtherRoleCanReadOrWriteDrafts(String role) {
        assertThat(owner.queryForObject("""
                select has_table_privilege(?, 'bodeul.voice_report_drafts', 'select')
                    or has_table_privilege(?, 'bodeul.voice_report_drafts', 'insert')
                    or has_table_privilege(?, 'bodeul.voice_report_drafts', 'update')
                    or has_table_privilege(?, 'bodeul.voice_report_drafts', 'delete')
                """, Boolean.class, role, role, role, role)).isFalse();
    }

    private Optional<ClaimedJob> claim() {
        return transaction.execute(status -> repository.claim("macmini-1", LEASE, MAX_ATTEMPTS));
    }

    private Settlement complete(UUID id, int attempt) {
        return transaction.execute(status -> repository.complete(id, attempt, RESULT));
    }

    private Settlement fail(UUID id, int attempt, String code, boolean retryable) {
        return transaction.execute(status -> repository.fail(id, attempt, code, retryable, MAX_ATTEMPTS));
    }

    /** 서버가 쓸 권한(bodeul_core_runtime)으로 넣는다. 넣기 권한과 정책도 같이 확인된다. */
    private UUID queue(String status, String storagePath) {
        List<UUID> ids = runtime.query("""
                insert into bodeul.voice_report_drafts (
                    companion_session_id, requested_by_user_id, client_request_id, status,
                    audio_storage_path, audio_content_type, audio_size_bytes,
                    department, speakers, consult_date, queued_at, expires_at)
                values (?, ?, ?, ?, ?, 'audio/mp4', 1048576, '내과', 2, current_date,
                        case when ? = 'QUEUED' then clock_timestamp() end, now() + interval '24 hours')
                returning id
                """, (resultSet, rowNumber) -> resultSet.getObject(1, UUID.class),
                SESSION, MANAGER, UUID.randomUUID(), status, storagePath, status);
        return ids.getFirst();
    }

    private void expireLease(UUID id) {
        owner.update("""
                update bodeul.voice_report_drafts
                   set claimed_at = now() - interval '2 hours', lease_expires_at = now() - interval '1 second'
                 where id = ?
                """, id);
    }

    private String status(UUID id) {
        return owner.queryForObject("select status from bodeul.voice_report_drafts where id = ?", String.class, id);
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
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
