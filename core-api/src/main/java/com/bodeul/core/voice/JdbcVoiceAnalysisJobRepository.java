package com.bodeul.core.voice;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Profile("database")
class JdbcVoiceAnalysisJobRepository implements VoiceAnalysisJobRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    JdbcVoiceAnalysisJobRepository(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional
    public Optional<ClaimedJob> claim(String workerId, Duration lease, int maxAttempts) {
        // 기한 안에 결과도 실패도 오지 않은 일감이다. 작업기가 꺼졌거나 인터넷이 끊긴 경우다.
        jdbcTemplate.update(
                """
                update bodeul.voice_report_drafts
                   set status = case when attempt >= :maxAttempts then 'FAILED' else 'QUEUED' end,
                       error_code = case when attempt >= :maxAttempts then 'lease_expired' else error_code end,
                       finished_at = case when attempt >= :maxAttempts then now() else finished_at end,
                       queued_at = case when attempt >= :maxAttempts then queued_at else now() end,
                       claimed_by = null,
                       claimed_at = null,
                       lease_expires_at = null,
                       updated_at = now()
                 where status = 'PROCESSING'
                   and lease_expires_at <= now()
                """,
                new MapSqlParameterSource("maxAttempts", maxAttempts));
        // 보관 기간이 지난 결과 원문(대화록 포함)을 비운다. 작업기가 물을 때마다 같이 치운다.
        jdbcTemplate.update(
                """
                update bodeul.voice_report_drafts
                   set result = null,
                       purged_at = now(),
                       status = case when status in ('UPLOADING', 'QUEUED') then 'FAILED' else status end,
                       error_code = case when status in ('UPLOADING', 'QUEUED') then 'expired' else error_code end,
                       updated_at = now()
                 where purged_at is null
                   and expires_at <= now()
                   and status <> 'PROCESSING'
                """,
                new MapSqlParameterSource());
        List<ClaimedJob> claimed = jdbcTemplate.query(
                """
                update bodeul.voice_report_drafts draft
                   set status = 'PROCESSING',
                       attempt = draft.attempt + 1,
                       claimed_by = :workerId,
                       claimed_at = now(),
                       lease_expires_at = now() + make_interval(secs => :leaseSeconds),
                       updated_at = now()
                 where draft.id = (
                        select candidate.id
                          from bodeul.voice_report_drafts candidate
                         where candidate.status = 'QUEUED'
                           and candidate.audio_storage_path is not null
                           and candidate.expires_at > now()
                           and exists (
                                select 1 from bodeul.companion_sessions s
                                 where s.id = candidate.companion_session_id
                                   and s.manager_user_id = candidate.requested_by_user_id
                                   and s.current_status not in ('CANCELED', 'COMPLETED'))
                         order by candidate.queued_at, candidate.id
                         limit 1
                           for update skip locked)
                returning draft.id, draft.attempt, draft.audio_storage_path,
                          draft.department, draft.speakers, draft.consult_date
                """,
                new MapSqlParameterSource()
                        .addValue("workerId", workerId)
                        .addValue("leaseSeconds", lease.toSeconds()),
                (resultSet, rowNumber) -> new ClaimedJob(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getInt("attempt"),
                        resultSet.getString("audio_storage_path"),
                        resultSet.getString("department"),
                        resultSet.getObject("speakers", Integer.class),
                        resultSet.getObject("consult_date", LocalDate.class)));
        return claimed.stream().findFirst();
    }

    @Override
    @Transactional
    public Settlement complete(UUID jobId, int attempt, String resultJson) {
        List<String> paths = jdbcTemplate.query(
                """
                update bodeul.voice_report_drafts
                   set status = 'READY',
                       result = cast(:result as jsonb),
                       error_code = null,
                       finished_at = now(),
                       claimed_at = null,
                       lease_expires_at = null,
                       updated_at = now()
                 where id = :id
                   and status = 'PROCESSING'
                   and attempt = :attempt
                   and lease_expires_at > now()
                   and expires_at > now()
                   and exists (
                        select 1 from bodeul.companion_sessions s
                         where s.id = voice_report_drafts.companion_session_id
                           and s.manager_user_id = voice_report_drafts.requested_by_user_id
                           and s.current_status not in ('CANCELED', 'COMPLETED'))
                returning coalesce(audio_storage_path, '')
                """,
                new MapSqlParameterSource()
                        .addValue("id", jobId)
                        .addValue("attempt", attempt)
                        .addValue("result", resultJson),
                (resultSet, rowNumber) -> resultSet.getString(1));
        if (paths.isEmpty()) {
            return rejected(jobId);
        }
        return new Settlement(Outcome.ACCEPTED, true, emptyToNull(paths.getFirst()));
    }

    @Override
    @Transactional
    public Settlement fail(UUID jobId, int attempt, String errorCode, boolean retryable, int maxAttempts) {
        List<Settlement> settled = jdbcTemplate.query(
                """
                update bodeul.voice_report_drafts
                   set status = case when :retryable and attempt < :maxAttempts then 'QUEUED' else 'FAILED' end,
                       error_code = :errorCode,
                       queued_at = case when :retryable and attempt < :maxAttempts then now() else queued_at end,
                       finished_at = case when :retryable and attempt < :maxAttempts then finished_at else now() end,
                       claimed_by = null,
                       claimed_at = null,
                       lease_expires_at = null,
                       updated_at = now()
                 where id = :id
                   and status = 'PROCESSING'
                   and attempt = :attempt
                   and lease_expires_at > now()
                returning status, coalesce(audio_storage_path, '')
                """,
                new MapSqlParameterSource()
                        .addValue("id", jobId)
                        .addValue("attempt", attempt)
                        .addValue("errorCode", errorCode)
                        .addValue("retryable", retryable)
                        .addValue("maxAttempts", maxAttempts),
                (resultSet, rowNumber) -> new Settlement(
                        Outcome.ACCEPTED,
                        "FAILED".equals(resultSet.getString(1)),
                        emptyToNull(resultSet.getString(2))));
        if (settled.isEmpty()) {
            return rejected(jobId);
        }
        return settled.getFirst();
    }

    private Settlement rejected(UUID jobId) {
        Integer found = jdbcTemplate.queryForObject(
                "select count(*) from bodeul.voice_report_drafts where id = :id",
                new MapSqlParameterSource("id", jobId),
                Integer.class);
        return found != null && found > 0 ? Settlement.notOwned() : Settlement.notFound();
    }

    private static String emptyToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }
}
