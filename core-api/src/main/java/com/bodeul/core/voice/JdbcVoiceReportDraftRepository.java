package com.bodeul.core.voice;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Profile("database")
class JdbcVoiceReportDraftRepository implements VoiceReportDraftRepository {

    private static final String COLUMNS = """
            id, companion_session_id, status, audio_storage_path, audio_content_type, audio_size_bytes,
            error_code, created_at, expires_at, expires_at <= now() as expired
            """;

    private final NamedParameterJdbcTemplate jdbcTemplate;

    JdbcVoiceReportDraftRepository(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<SessionAccess> findSession(UUID sessionId) {
        return jdbcTemplate.query(
                """
                select session.manager_user_id, session.current_status, session.report_generation_status,
                       appointment.department_name,
                       case when session.current_step_order > 0 then
                           session.guide_steps_snapshot -> (session.current_step_order - 1) ->> 'code'
                       end as step_code
                  from bodeul.companion_sessions session
                  join bodeul.appointment_requests appointment
                    on appointment.id = session.appointment_request_id
                 where session.id = :sessionId
                """,
                new MapSqlParameterSource("sessionId", sessionId),
                (resultSet, rowNumber) -> new SessionAccess(
                        resultSet.getObject("manager_user_id", UUID.class),
                        resultSet.getString("current_status"),
                        resultSet.getString("department_name"),
                        resultSet.getString("step_code"),
                        resultSet.getString("report_generation_status")))
                .stream().findFirst();
    }

    Optional<Draft> findByClientRequest(UUID sessionId, UUID clientRequestId) {
        return jdbcTemplate.query(
                "select " + COLUMNS + """
                  from bodeul.voice_report_drafts
                 where companion_session_id = :sessionId
                   and client_request_id = :clientRequestId
                   and requested_by_user_id = (select manager_user_id from bodeul.companion_sessions where id = :sessionId)
                """,
                new MapSqlParameterSource()
                        .addValue("sessionId", sessionId)
                        .addValue("clientRequestId", clientRequestId),
                (resultSet, rowNumber) -> toDraft(resultSet, null))
                .stream().findFirst();
    }

    int countCreatedWithinLastDay(UUID sessionId) {
        Integer count = jdbcTemplate.queryForObject(
                """
                select count(*)
                  from bodeul.voice_report_drafts
                 where companion_session_id = :sessionId
                   and created_at > now() - interval '24 hours'
                """,
                new MapSqlParameterSource("sessionId", sessionId),
                Integer.class);
        return count == null ? 0 : count;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Draft createOrGet(NewDraft draft, int dailyLimit) {
        // 잠금을 얻은 다음 문장에서 앞선 요청이 커밋한 초안까지 읽는다.
        if (jdbcTemplate.queryForList(
                """
                select id from bodeul.companion_sessions
                 where id = :sessionId and manager_user_id = :userId
                   for no key update
                """,
                new MapSqlParameterSource("sessionId", draft.sessionId())
                        .addValue("userId", draft.requestedByUserId()),
                UUID.class).isEmpty()) {
            throw VoiceAnalysisException.draftPermissionDenied();
        }
        Optional<Draft> existing = findByClientRequest(draft.sessionId(), draft.clientRequestId());
        if (existing.isPresent()) {
            return existing.get();
        }
        if (countCreatedWithinLastDay(draft.sessionId()) >= dailyLimit) {
            throw VoiceAnalysisException.draftLimitExceeded();
        }

        jdbcTemplate.update(
                """
                insert into bodeul.voice_report_drafts (
                    id, companion_session_id, requested_by_user_id, client_request_id, status,
                    audio_storage_path, audio_content_type, audio_size_bytes,
                    department, speakers, consult_date, expires_at)
                values (
                    :id, :sessionId, :userId, :clientRequestId, 'UPLOADING',
                    :storagePath, :contentType, :sizeBytes,
                    :department, :speakers, :consultDate,
                    now() + make_interval(secs => :retentionSeconds))
                on conflict (companion_session_id, client_request_id) do nothing
                """,
                new MapSqlParameterSource()
                        .addValue("id", draft.id())
                        .addValue("sessionId", draft.sessionId())
                        .addValue("userId", draft.requestedByUserId())
                        .addValue("clientRequestId", draft.clientRequestId())
                        .addValue("storagePath", draft.audioStoragePath())
                        .addValue("contentType", draft.audioContentType())
                        .addValue("sizeBytes", draft.audioSizeBytes())
                        .addValue("department", draft.department(), Types.VARCHAR)
                        .addValue("speakers", draft.speakers(), Types.INTEGER)
                        .addValue("consultDate", draft.consultDate(), Types.DATE)
                        .addValue("retentionSeconds", draft.retention().toSeconds()));
        // 같은 요청 번호로 먼저 만든 초안이 있으면 넣지 않고 그것을 돌려준다.
        return findByClientRequest(draft.sessionId(), draft.clientRequestId()).orElseThrow();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Draft> find(UUID sessionId, UUID draftId) {
        return jdbcTemplate.query(
                "select " + COLUMNS + """
                       , case when status = 'READY' and purged_at is null and expires_at > now()
                              then result::text end as result_json
                  from bodeul.voice_report_drafts
                 where id = :id
                   and companion_session_id = :sessionId
                   and requested_by_user_id = (select manager_user_id from bodeul.companion_sessions where id = :sessionId)
                """,
                new MapSqlParameterSource()
                        .addValue("id", draftId)
                        .addValue("sessionId", sessionId),
                (resultSet, rowNumber) -> toDraft(resultSet, resultSet.getString("result_json")))
                .stream().findFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Draft> findRecent(UUID sessionId, int limit) {
        return jdbcTemplate.query(
                "select " + COLUMNS + """
                  from bodeul.voice_report_drafts
                 where companion_session_id = :sessionId
                   and requested_by_user_id = (select manager_user_id from bodeul.companion_sessions where id = :sessionId)
                 order by created_at desc, id
                 limit :limit
                """,
                new MapSqlParameterSource()
                        .addValue("sessionId", sessionId)
                        .addValue("limit", limit),
                (resultSet, rowNumber) -> toDraft(resultSet, null));
    }

    @Override
    @Transactional
    public boolean markQueued(UUID sessionId, UUID draftId, long audioSizeBytes) {
        return jdbcTemplate.update(
                """
                update bodeul.voice_report_drafts
                   set status = 'QUEUED',
                       queued_at = now(),
                       audio_size_bytes = :sizeBytes,
                       updated_at = now()
                 where id = :id
                   and companion_session_id = :sessionId
                   and status = 'UPLOADING'
                   and expires_at > now()
                   and requested_by_user_id = (select manager_user_id from bodeul.companion_sessions where id = :sessionId)
                """,
                new MapSqlParameterSource()
                        .addValue("id", draftId)
                        .addValue("sessionId", sessionId)
                        .addValue("sizeBytes", audioSizeBytes)) == 1;
    }

    @Override
    @Transactional
    public Optional<String> close(
            UUID sessionId,
            UUID draftId,
            String outcome,
            Collection<String> fromStatuses) {
        // 닫는 순간 대화록이 든 결과 원문을 비운다. 처리 중이던 일감은 작업기의 결과가 와도 받지 않게 된다.
        return jdbcTemplate.query(
                """
                update bodeul.voice_report_drafts
                   set status = :outcome,
                       result = null,
                       purged_at = coalesce(purged_at, now()),
                       finished_at = coalesce(finished_at, now()),
                       claimed_by = null,
                       claimed_at = null,
                       lease_expires_at = null,
                       updated_at = now()
                 where id = :id
                   and companion_session_id = :sessionId
                   and status in (:fromStatuses)
                   and requested_by_user_id = (select manager_user_id from bodeul.companion_sessions where id = :sessionId)
                returning coalesce(audio_storage_path, '')
                """,
                new MapSqlParameterSource()
                        .addValue("id", draftId)
                        .addValue("sessionId", sessionId)
                        .addValue("outcome", outcome)
                        .addValue("fromStatuses", List.copyOf(fromStatuses)),
                (resultSet, rowNumber) -> resultSet.getString(1))
                .stream().findFirst();
    }

    private static Draft toDraft(ResultSet resultSet, String resultJson) throws SQLException {
        Timestamp createdAt = resultSet.getTimestamp("created_at");
        Timestamp expiresAt = resultSet.getTimestamp("expires_at");
        return new Draft(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("companion_session_id", UUID.class),
                resultSet.getString("status"),
                resultSet.getString("audio_storage_path"),
                resultSet.getString("audio_content_type"),
                resultSet.getObject("audio_size_bytes", Long.class),
                resultSet.getString("error_code"),
                createdAt.toInstant(),
                expiresAt.toInstant(),
                resultSet.getBoolean("expired"),
                resultJson);
    }
}
