package com.bodeul.core.account;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;
import java.util.Optional;

import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@Profile("database")
class JdbcAccountDeletionImpactRepository implements AccountDeletionImpactRepository {

    private static final String INSPECT_ACCOUNT = """
            select *
            from bodeul.account_deletion_postgres_inventory(:userId)
            """;

    private final NamedParameterJdbcTemplate jdbcTemplate;

    JdbcAccountDeletionImpactRepository(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public PostgreSqlImpact inspect(UUID userId) {
        PostgreSqlImpact impact = jdbcTemplate.queryForObject(
                INSPECT_ACCOUNT,
                new MapSqlParameterSource("userId", userId),
                (resultSet, rowNumber) -> new PostgreSqlImpact(
                        requiredCount(resultSet, "profile_count"),
                        requiredCount(resultSet, "appointment_count"),
                        requiredCount(resultSet, "active_appointment_count"),
                        requiredCount(resultSet, "companion_session_count"),
                        requiredCount(resultSet, "active_companion_session_count"),
                        requiredCount(resultSet, "session_report_count"),
                        requiredCount(resultSet, "appointment_follow_up_count"),
                        requiredCount(resultSet, "assignment_audit_count"),
                        requiredCount(resultSet, "related_chat_message_count"),
                        requiredCount(resultSet, "sent_chat_message_count"),
                        requiredCount(resultSet, "related_chat_attachment_count"),
                        requiredCount(resultSet, "related_chat_read_receipt_count"),
                        requiredCount(resultSet, "related_location_count"),
                        requiredCount(resultSet, "active_legal_hold_count"),
                        requiredCount(resultSet, "bank_transfer_payment_count"),
                        requiredCount(resultSet, "payment_event_count")));
        if (impact == null) {
            throw new DataRetrievalFailureException("계정 삭제 영향도 집계 결과를 확인할 수 없습니다.");
        }
        return impact;
    }

    @Override
    public Optional<BookingApprovalImpact> inspectBookingApprovals(UUID userId) {
        // V24 적용 전에도 기존 집계는 유지하되 새 저장소를 0건으로 오인하지 않는다.
        Boolean schemaReady = jdbcTemplate.queryForObject("""
                select to_regclass('bodeul.guardian_booking_approvals') is not null
                   and to_regclass('bodeul.guardian_booking_approval_events') is not null
                """, new MapSqlParameterSource(), Boolean.class);
        if (schemaReady == null) throw new DataRetrievalFailureException("승인 저장소 적용 상태를 확인할 수 없습니다.");
        if (!schemaReady) return Optional.empty();
        BookingApprovalImpact impact = jdbcTemplate.queryForObject("""
                select
                    (select count(*) from bodeul.guardian_booking_approvals
                     where patient_user_id = :userId or guardian_user_id = :userId) as approval_count,
                    (select count(*) from bodeul.guardian_booking_approvals
                     where (patient_user_id = :userId or guardian_user_id = :userId)
                       and revoked_at is null and granted_at <= now() and expires_at > now()) as active_approval_count,
                    (select count(*) from bodeul.guardian_booking_approval_events
                     where patient_user_id = :userId or guardian_user_id = :userId) as audit_count
                """, new MapSqlParameterSource("userId", userId),
                (resultSet, row) -> new BookingApprovalImpact(requiredCount(resultSet, "approval_count"),
                        requiredCount(resultSet, "active_approval_count"), requiredCount(resultSet, "audit_count")));
        if (impact == null) throw new DataRetrievalFailureException("승인 영향도 집계를 확인할 수 없습니다.");
        return Optional.of(impact);
    }

    @Override
    public Optional<BookingDraftImpact> inspectBookingDrafts(UUID userId) {
        Boolean schemaReady = jdbcTemplate.queryForObject(
                "select to_regclass('bodeul.guardian_booking_drafts') is not null",
                new MapSqlParameterSource(), Boolean.class);
        if (schemaReady == null) throw new DataRetrievalFailureException("예약 원문 저장소 적용 상태를 확인할 수 없습니다.");
        if (!schemaReady) return Optional.empty();
        BookingDraftImpact impact = jdbcTemplate.queryForObject("""
                select count(*) as draft_count,
                       count(*) filter (where appointment_body is not null) as original_count,
                       count(*) filter (where expires_at > now()) as active_draft_count
                from bodeul.guardian_booking_drafts
                where patient_user_id = :userId or guardian_user_id = :userId
                """, new MapSqlParameterSource("userId", userId),
                (resultSet, row) -> new BookingDraftImpact(requiredCount(resultSet, "draft_count"),
                        requiredCount(resultSet, "original_count"), requiredCount(resultSet, "active_draft_count")));
        if (impact == null) throw new DataRetrievalFailureException("예약 원문 영향도 집계를 확인할 수 없습니다.");
        return Optional.of(impact);
    }

    @Override
    public Optional<PreviewMemberImpact> inspectPreviewMember(UUID userId) {
        Boolean ready = jdbcTemplate.queryForObject(
                "select to_regprocedure('bodeul.preview_member_inventory(uuid)') is not null",
                new MapSqlParameterSource(), Boolean.class);
        if (ready == null) throw new DataRetrievalFailureException("회원 부가 정보 저장소 상태를 확인할 수 없습니다.");
        if (!ready) return Optional.empty();
        PreviewMemberImpact counts = jdbcTemplate.queryForObject(
                "select * from bodeul.preview_member_inventory(:userId)",
                new MapSqlParameterSource("userId", userId), (rs, row) -> new PreviewMemberImpact(
                        requiredCount(rs, "choice_count"), requiredCount(rs, "care_count"),
                        requiredCount(rs, "cancellation_count"), requiredCount(rs, "introduction_count"),
                        requiredCount(rs, "gender_count"), requiredCount(rs, "portrait_count"),
                        requiredCount(rs, "qualification_count"), requiredCount(rs, "qualification_image_count")));
        if (counts == null || counts.qualificationImages() > counts.qualifications()) {
            throw new DataRetrievalFailureException("회원 부가 정보 영향도 집계를 확인할 수 없습니다.");
        }
        return Optional.of(counts);
    }

    @Override
    public Optional<PreviewManagerImpact> inspectPreviewManagerHolds(UUID userId) {
        Boolean ready = jdbcTemplate.queryForObject("""
                select count(*) = 2 from pg_catalog.pg_attribute
                where attrelid = to_regclass('bodeul.appointment_requests')
                  and attname in ('preview_manager_id', 'preview_payment_until')
                  and not attisdropped
                """, new MapSqlParameterSource(), Boolean.class);
        if (ready == null) throw new DataRetrievalFailureException("매칭 대기 열을 확인할 수 없습니다.");
        if (!ready) return Optional.empty();

        // 입금 전에는 정식 배정이 없다. 만료 뒤에도 남아 있는 참조와 유효한 대기를 구분한다.
        PreviewManagerImpact impact = jdbcTemplate.queryForObject("""
                select count(*) as hold_count,
                       count(*) filter (where status = 'REQUESTED'
                           and payment_status_code = 'PREVIEW_DEPOSIT_DUE'
                           and preview_payment_until > statement_timestamp()) as active_hold_count
                from bodeul.appointment_requests
                where preview_manager_id = :userId
                """, new MapSqlParameterSource("userId", userId),
                (rs, row) -> new PreviewManagerImpact(requiredCount(rs, "hold_count"),
                        requiredCount(rs, "active_hold_count")));
        if (impact == null || impact.activeHoldCount() > impact.holdCount()) {
            throw new DataRetrievalFailureException("매칭 대기 영향도 집계를 확인할 수 없습니다.");
        }
        return Optional.of(impact);
    }

    @Override
    public SessionRecordImpact inspectSessionRecords(UUID userId) {
        var schema = jdbcTemplate.queryForObject("""
                select to_regclass('bodeul.voice_report_drafts') is not null as voice,
                       to_regclass('bodeul.companion_final_checks') is not null as final_checks,
                       to_regclass('bodeul.companion_step_notes') is not null as step_notes
                """, new MapSqlParameterSource(), (rs, row) ->
                new SessionRecordSchema(rs.getBoolean("voice"), rs.getBoolean("final_checks"),
                        rs.getBoolean("step_notes")));
        if (schema == null) throw new DataRetrievalFailureException("동행 기록 저장소 상태를 확인할 수 없습니다.");

        // 연결 보호자나 재배정된 매니저가 아닌 환자 본인과 실제 작성자의 기록만 센다.
        var params = new MapSqlParameterSource("userId", userId);
        Optional<Long> voice = schema.voice() ? countSessionRecords("""
                select count(*) from bodeul.voice_report_drafts d
                join bodeul.companion_sessions s on s.id = d.companion_session_id
                join bodeul.appointment_requests a on a.id = s.appointment_request_id
                where a.patient_user_id = :userId or d.requested_by_user_id = :userId
                """, params) : Optional.empty();
        Optional<Long> checks = schema.finalChecks() ? countSessionRecords("""
                select count(*) from bodeul.companion_final_checks f
                join bodeul.companion_sessions s on s.id = f.session_id
                join bodeul.appointment_requests a on a.id = s.appointment_request_id
                where a.patient_user_id = :userId or f.manager_user_id = :userId
                """, params) : Optional.empty();
        Optional<Long> steps = schema.stepNotes() ? countSessionRecords("""
                select count(*) from bodeul.companion_step_notes n
                join bodeul.companion_sessions s on s.id = n.session_id
                join bodeul.appointment_requests a on a.id = s.appointment_request_id
                where a.patient_user_id = :userId or n.manager_user_id = :userId
                """, params) : Optional.empty();
        return new SessionRecordImpact(voice, checks, steps);
    }

    private record SessionRecordSchema(boolean voice, boolean finalChecks, boolean stepNotes) { }

    private Optional<Long> countSessionRecords(String sql, MapSqlParameterSource params) {
        Long count = jdbcTemplate.queryForObject(sql, params, Long.class);
        if (count == null || count < 0) {
            throw new DataRetrievalFailureException("동행 기록 영향도 집계를 확인할 수 없습니다.");
        }
        return Optional.of(count);
    }

    private long requiredCount(ResultSet resultSet, String column) throws SQLException {
        Long count = resultSet.getObject(column, Long.class);
        if (count == null || count < 0) {
            throw new DataRetrievalFailureException(
                    "계정 삭제 영향도 집계 열을 확인할 수 없습니다: " + column);
        }
        return count;
    }
}
