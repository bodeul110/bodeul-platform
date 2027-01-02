package com.bodeul.core.session;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.session.CompanionSessionRepository.GuideSnapshotRecord;
import com.bodeul.core.session.CompanionSessionRepository.GuideStepRecord;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Profile("database")
class JdbcCompanionSessionRepository implements CompanionSessionRepository {

    private boolean hasStepNotesSchema() {
        // 단계 기록과 최종 상태를 함께 조회하므로 부분 롤백 중에는 기존 동행 조회만 유지한다.
        return Boolean.TRUE.equals(jdbcTemplate.getJdbcTemplate().queryForObject("""
                select to_regclass('bodeul.companion_step_notes') is not null
                   and to_regclass('bodeul.companion_final_checks') is not null
                """, Boolean.class));
    }

    @Override
    public java.util.Map<UUID, List<SessionStepNotes.Row>> findStepNotes(List<UUID> ids) {
        if (ids.isEmpty() || !hasStepNotesSchema()) return java.util.Map.of();
        return jdbcTemplate.query("""
                select s.id, n.step_code, n.body, n.completed_at, f.condition_code
                from bodeul.companion_sessions s
                left join bodeul.companion_step_notes n on n.session_id = s.id
                    and n.manager_user_id = s.manager_user_id and n.expires_at > now()
                left join bodeul.companion_final_checks f on f.session_id = s.id
                    and f.manager_user_id = s.manager_user_id and f.submitted and f.expires_at > now()
                where s.id in (:ids) and (n.session_id is not null or f.session_id is not null)
                """, new MapSqlParameterSource("ids", ids), (rs, row) -> {
                    Timestamp time = rs.getTimestamp("completed_at");
                    return new SessionStepNotes.Row(rs.getObject("id", UUID.class), rs.getString("step_code"),
                            rs.getString("body"), time == null ? null : time.toInstant(), rs.getString("condition_code"));
                }).stream().collect(java.util.stream.Collectors.groupingBy(SessionStepNotes.Row::sessionId));
    }

    @Override
    public void storeStepNote(UUID sessionId, UUID managerId, SessionStepNotes.Edit note) {
        if (!hasStepNotesSchema()) throw CompanionSessionException.stepNotesUnavailable();
        int updated = jdbcTemplate.update("""
                insert into bodeul.companion_step_notes as n (session_id, manager_user_id, step_code, body)
                select id, manager_user_id, :code, :body from bodeul.companion_sessions
                where id = :id and manager_user_id = :manager and current_step_order > 0
                    and guide_steps_snapshot -> (current_step_order - 1) ->> 'code' = :code
                    and care_ended_at is null and current_status not in ('COMPLETED', 'CANCELED', 'CARE_ENDED')
                on conflict (session_id, step_code) do update set body = excluded.body
                where n.manager_user_id = excluded.manager_user_id and n.completed_at is null
                    and n.expires_at > now() and (n.legal_hold_until is null or n.legal_hold_until <= now())
                """, new MapSqlParameterSource("id", sessionId).addValue("manager", managerId)
                        .addValue("code", note.stepCode()).addValue("body", note.text()));
        if (updated != 1) throw CompanionSessionException.stateConflict();
    }

    @Override
    public boolean hasFinalCheckSchema() {
        // 미리보기 서버 배포와 별도인 V29 적용 전에도 기존 리포트 조회는 유지한다.
        return Boolean.TRUE.equals(jdbcTemplate.getJdbcTemplate().queryForObject(
                "select to_regclass('bodeul.companion_final_checks') is not null", Boolean.class));
    }

    @Override
    public boolean lockFinalCheckSession(UUID sessionId, UUID managerId) {
        return !jdbcTemplate.queryForList("""
                select id from bodeul.companion_sessions
                where id = :session and manager_user_id = :manager for update
                """, new MapSqlParameterSource("session", sessionId).addValue("manager", managerId), UUID.class).isEmpty();
    }

    @Override
    public Optional<PatientFinalCheck.Stored> findFinalCheck(UUID sessionId) {
        return jdbcTemplate.query("""
                select f.revision, f.condition_code, f.belongings_checked, f.notify_guardian, f.guardian_note, f.submitted
                from bodeul.companion_final_checks f join bodeul.companion_sessions s
                  on s.id = f.session_id and s.manager_user_id = f.manager_user_id
                where f.session_id = :session and f.expires_at > now()
                """, new MapSqlParameterSource("session", sessionId), (rs, n) -> new PatientFinalCheck.Stored(
                    rs.getLong("revision"), new PatientFinalCheck(rs.getString("condition_code"),
                    rs.getBoolean("belongings_checked"), rs.getBoolean("notify_guardian"), rs.getString("guardian_note")),
                    rs.getBoolean("submitted"))).stream().findFirst();
    }

    @Override
    public void storeFinalCheck(UUID sessionId, UUID managerId, PatientFinalCheck.Stored value) {
        var form = value.form();
        int changed = jdbcTemplate.update("""
                insert into bodeul.companion_final_checks as existing
                  (session_id, manager_user_id, revision, condition_code, belongings_checked,
                   notify_guardian, guardian_note, submitted, expires_at)
                values (:session, :manager, :revision, :condition, :belongings, :notify, :note, :submitted,
                        now() + case when :submitted then interval '1 year' else interval '1 day' end)
                on conflict (session_id) do update set manager_user_id=excluded.manager_user_id,
                    revision=excluded.revision, condition_code=excluded.condition_code,
                    belongings_checked=excluded.belongings_checked, notify_guardian=excluded.notify_guardian,
                    guardian_note=excluded.guardian_note, submitted=excluded.submitted, expires_at=excluded.expires_at
                where existing.legal_hold_until is null or existing.legal_hold_until <= now()
                """, new MapSqlParameterSource("session", sessionId).addValue("manager", managerId)
                    .addValue("revision", value.revision()).addValue("condition", form.condition())
                    .addValue("belongings", form.belongings()).addValue("notify", form.notifyGuardian())
                    .addValue("note", form.guardianNote()).addValue("submitted", value.submitted()));
        if (changed != 1) throw CompanionSessionException.stateConflict();
    }

    private static final String SESSION_SELECT = """
            select
                session.id,
                session.firestore_id,
                session.appointment_request_id,
                session.manager_user_id,
                appointment.patient_user_id,
                appointment.guardian_user_id,
                session.current_step_order,
                coalesce(jsonb_array_length(session.guide_steps_snapshot), 0) as total_step_count,
                session.guide_id,
                session.guide_revision,
                session.guide_step_contract_version,
                session.guide_steps_snapshot::text as guide_steps_snapshot,
                session.guide_snapshot_source,
                session.current_status,
                session.guardian_update,
                session.location_summary,
                session.field_photo_note,
                session.medication_note,
                session.pharmacy_summary,
                session.pre_consultation_confirmed,
                session.prescription_collected,
                session.pharmacy_completed,
                session.medication_guidance_completed,
                session.live_location_sharing_active,
                session.live_location_sharing_started_at,
                session.location_alert_stage,
                session.location_alert_sent_at,
                session.care_ended_at,
                session.manager_journal,
                session.report_generation_status,
                session.report_generation_attempts,
                session.report_generation_last_error,
                session.report_generation_updated_at,
                coalesce((
                    select jsonb_agg(jsonb_build_object(
                        'id', artifact.id,
                        'purpose', artifact.purpose,
                        'fileName', artifact.file_name,
                        'contentType', artifact.content_type,
                        'sizeBytes', artifact.size_bytes,
                        'createdAt', artifact.created_at
                    ) order by artifact.purpose, artifact.item_order)
                    from bodeul.companion_session_artifacts artifact
                    where artifact.companion_session_id = session.id
                ), '[]'::jsonb)::text as artifacts_json,
                session.version,
                session.started_at,
                session.completed_at,
                session.canceled_at
            from bodeul.companion_sessions session
            join bodeul.appointment_requests appointment
              on appointment.id = session.appointment_request_id
            """;

    private static final String REPORT_SELECT = """
            select
                id,
                firestore_id,
                companion_session_id,
                summary,
                treatment_notes,
                medication_notes,
                medication_name,
                medication_change_summary,
                medication_schedule_note,
                medication_comparison_decision_code,
                medication_comparison_note,
                next_visit_at,
                next_visit_note,
                version
            from bodeul.session_reports
            """;

    private static final RowMapper<ReportRecord> REPORT_MAPPER =
            (resultSet, rowNumber) -> mapReport(resultSet);

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final RowMapper<SessionRecord> sessionMapper;
    private final boolean preConsultationEnforcement;

    JdbcCompanionSessionRepository(
            NamedParameterJdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper,
            CompanionSessionProperties properties) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.sessionMapper = (resultSet, rowNumber) -> mapSession(resultSet);
        this.preConsultationEnforcement = properties.isPreConsultationEnforcement();
    }

    @Override
    public List<SessionRecord> findAllForUser(UUID userId, AppUserRole role) {
        String userColumn = switch (role) {
            case PATIENT -> "appointment.patient_user_id";
            case GUARDIAN -> "appointment.guardian_user_id";
            case MANAGER -> "session.manager_user_id";
            default -> throw new IllegalArgumentException("지원하지 않는 동행 세션 조회 역할입니다.");
        };
        return jdbcTemplate.query(
                SESSION_SELECT
                        + "where " + userColumn + " = :userId "
                        + "order by appointment.appointment_at desc, session.created_at desc limit 100",
                new MapSqlParameterSource("userId", userId),
                sessionMapper);
    }

    @Override
    public Optional<SessionRecord> findById(UUID sessionId) {
        return querySession(
                SESSION_SELECT + "where session.id = :sessionId limit 1",
                new MapSqlParameterSource("sessionId", sessionId));
    }

    @Override
    public Optional<ReportRecord> findReportBySessionId(UUID sessionId) {
        return queryReport(
                REPORT_SELECT + "where companion_session_id = :sessionId limit 1",
                new MapSqlParameterSource("sessionId", sessionId));
    }

    @Override
    public Optional<SessionRecord> updateDetails(
            UUID sessionId,
            UUID managerUserId,
            long expectedVersion,
            SessionPatch patch) {
        String sql = """
                update bodeul.companion_sessions
                set guardian_update = coalesce(:guardianUpdate, guardian_update),
                    location_summary = coalesce(:locationSummary, location_summary),
                    field_photo_note = coalesce(:fieldPhotoNote, field_photo_note),
                    medication_note = coalesce(:medicationNote, medication_note),
                    pharmacy_summary = coalesce(:pharmacySummary, pharmacy_summary),
                    pre_consultation_confirmed = coalesce(
                        :preConsultationConfirmed,
                        pre_consultation_confirmed
                    ),
                    prescription_collected = coalesce(:prescriptionCollected, prescription_collected),
                    pharmacy_completed = coalesce(:pharmacyCompleted, pharmacy_completed),
                    medication_guidance_completed = coalesce(
                        :medicationGuidanceCompleted,
                        medication_guidance_completed
                    ),
                    live_location_sharing_active = coalesce(
                        :liveLocationSharingActive,
                        live_location_sharing_active
                    ),
                    live_location_sharing_started_at = case
                        when :liveLocationSharingActive = true
                            then coalesce(live_location_sharing_started_at, now())
                        when :liveLocationSharingActive = false then null
                        else live_location_sharing_started_at
                    end,
                    location_alert_stage = coalesce(:locationAlertStage, location_alert_stage),
                    location_alert_sent_at = case
                        when :locationAlertStage = 'none' then null
                        when :locationAlertStage is not null
                             and :locationAlertStage <> location_alert_stage then now()
                        else location_alert_sent_at
                    end,
                    updated_at = now(),
                    version = version + 1
                where id = :sessionId
                  and manager_user_id = :managerUserId
                  and current_status not in ('CARE_ENDED', 'COMPLETED', 'CANCELED')
                  and version = :expectedVersion
                """;
        int updated = jdbcTemplate.update(sql, new MapSqlParameterSource()
                .addValue("sessionId", sessionId)
                .addValue("managerUserId", managerUserId)
                .addValue("expectedVersion", expectedVersion)
                .addValue("guardianUpdate", patch.guardianUpdate(), Types.VARCHAR)
                .addValue("locationSummary", patch.locationSummary(), Types.VARCHAR)
                .addValue("fieldPhotoNote", patch.fieldPhotoNote(), Types.VARCHAR)
                .addValue("medicationNote", patch.medicationNote(), Types.VARCHAR)
                .addValue("pharmacySummary", patch.pharmacySummary(), Types.VARCHAR)
                .addValue(
                        "preConsultationConfirmed",
                        patch.preConsultationConfirmed(),
                        Types.BOOLEAN)
                .addValue("prescriptionCollected", patch.prescriptionCollected(), Types.BOOLEAN)
                .addValue("pharmacyCompleted", patch.pharmacyCompleted(), Types.BOOLEAN)
                .addValue(
                        "medicationGuidanceCompleted",
                        patch.medicationGuidanceCompleted(),
                        Types.BOOLEAN)
                .addValue(
                        "liveLocationSharingActive",
                        patch.liveLocationSharingActive(),
                        Types.BOOLEAN)
                .addValue("locationAlertStage", patch.locationAlertStage(), Types.VARCHAR));
        return updated == 1 ? findById(sessionId) : Optional.empty();
    }

    @Override
    public Optional<SessionRecord> advance(
            UUID sessionId,
            UUID managerUserId,
            long expectedVersion,
            UUID appointmentRequestId) {
        if (!markAppointmentInProgress(appointmentRequestId)) {
            return Optional.empty();
        }

        String sql = """
                update bodeul.companion_sessions
                set current_step_order = current_step_order + 1,
                    current_status = case
                        when current_step_order + 1 <= 1 then 'MEETING'
                        when current_step_order + 1 = 2 then 'WAITING'
                        when current_step_order + 1 <= 4 then 'IN_TREATMENT'
                        else 'PAYMENT'
                    end,
                    started_at = coalesce(started_at, now()),
                    updated_at = now(),
                    version = version + 1
                where id = :sessionId
                  and manager_user_id = :managerUserId
                  and current_status not in ('CARE_ENDED', 'COMPLETED', 'CANCELED')
                  and version = :expectedVersion
                  and guide_steps_snapshot is not null
                  and jsonb_typeof(guide_steps_snapshot) = 'array'
                  and current_step_order >= 0
                  and current_step_order < jsonb_array_length(guide_steps_snapshot)
                  and (
                      (
                          guide_snapshot_source = 'HOSPITAL_GUIDE_STEP_CODE_V1'
                          and guide_step_contract_version = 1
                      )
                      or guide_snapshot_source = 'LEGACY_CORE_7_V1'
                  )
                  and bodeul.is_valid_guide_steps_v1(guide_steps_snapshot)
                  and (
                      not :preConsultationEnforcement
                      or current_step_order = 0
                      or guide_steps_snapshot -> (current_step_order - 1) ->> 'code'
                          <> 'PRE_CONSULTATION'
                      or pre_consultation_confirmed
                  )
                """;
        int updated = jdbcTemplate.update(sql, new MapSqlParameterSource()
                .addValue("sessionId", sessionId)
                .addValue("managerUserId", managerUserId)
                .addValue("expectedVersion", expectedVersion)
                .addValue("preConsultationEnforcement", preConsultationEnforcement));
        return updated == 1 ? findById(sessionId) : Optional.empty();
    }

    @Override
    @Transactional
    public Optional<SessionRecord> endCare(
            UUID sessionId,
            UUID managerUserId,
            long expectedVersion,
            UUID appointmentRequestId,
            boolean exposeCareEndedStatus) {
        String sql = """
                update bodeul.companion_sessions
                set current_step_order = current_step_order + 1,
                    current_status = case
                        when :exposeCareEndedStatus then 'CARE_ENDED'
                        else current_status
                    end,
                    care_ended_at = coalesce(care_ended_at, now()),
                    live_location_sharing_active = false,
                    live_location_sharing_started_at = null,
                    updated_at = now(),
                    version = version + 1
                where id = :sessionId
                  and manager_user_id = :managerUserId
                  and current_status not in ('CARE_ENDED', 'COMPLETED', 'CANCELED')
                  and version = :expectedVersion
                  and guide_steps_snapshot is not null
                  and jsonb_typeof(guide_steps_snapshot) = 'array'
                  and current_step_order between 1 and jsonb_array_length(guide_steps_snapshot) - 1
                  and guide_steps_snapshot -> (current_step_order - 1) ->> 'code'
                      = 'CARE_COMPLETION'
                """;
        int updated = jdbcTemplate.update(sql, new MapSqlParameterSource()
                .addValue("sessionId", sessionId)
                .addValue("managerUserId", managerUserId)
                .addValue("expectedVersion", expectedVersion)
                .addValue("exposeCareEndedStatus", exposeCareEndedStatus));
        if (updated == 1) {
            if (!markAppointmentInProgress(appointmentRequestId)) {
                throw new DataRetrievalFailureException("동행 중인 예약 상태를 갱신하지 못했습니다.");
            }
            return findById(sessionId);
        }
        return findById(sessionId).filter(session ->
                managerUserId.equals(session.managerUserId())
                        && session.careEndedAt() != null
                        && !"CANCELED".equals(session.currentStatus()));
    }

    @Override
    @Transactional
    public Optional<SessionRecord> finalizeSession(
            UUID sessionId,
            UUID managerUserId,
            long expectedVersion,
            UUID appointmentRequestId,
            String managerJournal,
            boolean allowLegacyCompletion) {
        String sql = """
                update bodeul.companion_sessions
                set current_status = 'COMPLETED',
                    care_ended_at = coalesce(care_ended_at, now()),
                    manager_journal = :managerJournal,
                    report_generation_status = 'PENDING',
                    report_generation_last_error = '',
                    report_generation_updated_at = now(),
                    completed_at = coalesce(completed_at, now()),
                    live_location_sharing_active = false,
                    live_location_sharing_started_at = null,
                    updated_at = now(),
                    version = version + 1
                where id = :sessionId
                  and manager_user_id = :managerUserId
                  and version = :expectedVersion
                  and (
                      current_status = 'CARE_ENDED'
                      or (
                          :allowLegacyCompletion
                          and current_status not in ('COMPLETED', 'CANCELED')
                          and guide_steps_snapshot is not null
                          and jsonb_typeof(guide_steps_snapshot) = 'array'
                          and current_step_order = jsonb_array_length(guide_steps_snapshot)
                      )
                  )
                """;
        int updated = jdbcTemplate.update(sql, new MapSqlParameterSource()
                .addValue("sessionId", sessionId)
                .addValue("managerUserId", managerUserId)
                .addValue("expectedVersion", expectedVersion)
                .addValue("managerJournal", managerJournal)
                .addValue("allowLegacyCompletion", allowLegacyCompletion));
        if (updated != 1) {
            return findById(sessionId).filter(session ->
                    managerUserId.equals(session.managerUserId())
                            && "COMPLETED".equals(session.currentStatus()));
        }
        if (!markAppointmentCompleted(appointmentRequestId)) {
            throw new DataRetrievalFailureException("완료된 동행의 예약 상태를 갱신하지 못했습니다.");
        }
        return findById(sessionId);
    }

    @Override
    @Transactional
    public ReportRecord saveReportAndMarkReady(UUID sessionId, ReportMutation report) {
        List<String> statuses = jdbcTemplate.queryForList(
                """
                select report_generation_status
                from bodeul.companion_sessions
                where id = :sessionId and current_status = 'COMPLETED'
                for update
                """,
                new MapSqlParameterSource("sessionId", sessionId),
                String.class);
        if (statuses.isEmpty()) {
            throw new DataRetrievalFailureException("완료된 동행 세션을 찾을 수 없습니다.");
        }
        if ("READY".equals(statuses.get(0))) {
            return findReportBySessionId(sessionId)
                    .orElseThrow(() -> new DataRetrievalFailureException(
                            "완료된 동행의 리포트를 찾을 수 없습니다."));
        }
        ReportRecord savedReport = upsertReport(sessionId, report);
        String sql = """
                update bodeul.companion_sessions
                set report_generation_status = 'READY',
                    report_generation_attempts = report_generation_attempts + 1,
                    report_generation_last_error = '',
                    report_generation_updated_at = now(),
                    updated_at = now()
                where id = :sessionId
                  and current_status = 'COMPLETED'
                """;
        if (jdbcTemplate.update(
                sql,
                new MapSqlParameterSource("sessionId", sessionId)) != 1) {
            throw new DataRetrievalFailureException("완료된 동행의 리포트 상태를 갱신하지 못했습니다.");
        }
        return savedReport;
    }

    @Override
    @Transactional
    public void markReportGenerationFailed(UUID sessionId, String errorMessage) {
        String sql = """
                update bodeul.companion_sessions
                set report_generation_status = 'FAILED',
                    report_generation_attempts = report_generation_attempts + 1,
                    report_generation_last_error = :errorMessage,
                    report_generation_updated_at = now(),
                    updated_at = now()
                where id = :sessionId
                  and current_status = 'COMPLETED'
                  and report_generation_status <> 'READY'
                """;
        jdbcTemplate.update(sql, new MapSqlParameterSource()
                .addValue("sessionId", sessionId)
                .addValue("errorMessage", errorMessage));
    }

    private boolean markAppointmentInProgress(UUID appointmentRequestId) {
        String sql = """
                update bodeul.appointment_requests
                set status = 'IN_PROGRESS',
                    updated_at = now(),
                    version = version + case when status = 'MATCHED' then 1 else 0 end
                where id = :appointmentRequestId
                  and status in ('MATCHED', 'IN_PROGRESS')
                """;
        return jdbcTemplate.update(
                sql,
                new MapSqlParameterSource("appointmentRequestId", appointmentRequestId)) == 1;
    }

    private boolean markAppointmentCompleted(UUID appointmentRequestId) {
        String sql = """
                update bodeul.appointment_requests
                set status = 'COMPLETED',
                    updated_at = now(),
                    version = version + case when status = 'COMPLETED' then 0 else 1 end
                where id = :appointmentRequestId
                  and status in ('MATCHED', 'IN_PROGRESS', 'COMPLETED')
                """;
        return jdbcTemplate.update(
                sql,
                new MapSqlParameterSource("appointmentRequestId", appointmentRequestId)) == 1;
    }

    private ReportRecord upsertReport(UUID sessionId, ReportMutation report) {
        String sql = """
                insert into bodeul.session_reports (
                    companion_session_id,
                    summary,
                    treatment_notes,
                    medication_notes,
                    medication_name,
                    medication_change_summary,
                    medication_schedule_note,
                    medication_comparison_decision_code,
                    medication_comparison_note,
                    next_visit_at,
                    next_visit_note
                ) values (
                    :sessionId,
                    :summary,
                    :treatmentNotes,
                    :medicationNotes,
                    :medicationName,
                    :medicationChangeSummary,
                    :medicationScheduleNote,
                    :medicationComparisonDecisionCode,
                    :medicationComparisonNote,
                    :nextVisitAt,
                    :nextVisitNote
                )
                on conflict (companion_session_id) do update
                set summary = excluded.summary,
                    treatment_notes = excluded.treatment_notes,
                    medication_notes = excluded.medication_notes,
                    medication_name = excluded.medication_name,
                    medication_change_summary = excluded.medication_change_summary,
                    medication_schedule_note = excluded.medication_schedule_note,
                    medication_comparison_decision_code = excluded.medication_comparison_decision_code,
                    medication_comparison_note = excluded.medication_comparison_note,
                    next_visit_at = excluded.next_visit_at,
                    next_visit_note = excluded.next_visit_note,
                    updated_at = now(),
                    version = bodeul.session_reports.version + 1
                returning id
                """;
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("sessionId", sessionId)
                .addValue("summary", report.summary())
                .addValue("treatmentNotes", report.treatmentNotes())
                .addValue("medicationNotes", report.medicationNotes())
                .addValue("medicationName", report.medicationName())
                .addValue("medicationChangeSummary", report.medicationChangeSummary())
                .addValue("medicationScheduleNote", report.medicationScheduleNote())
                .addValue("medicationComparisonDecisionCode", report.medicationComparisonDecisionCode())
                .addValue("medicationComparisonNote", report.medicationComparisonNote())
                .addValue(
                        "nextVisitAt",
                        report.nextVisitAt() == null ? null : Timestamp.from(report.nextVisitAt()),
                        Types.TIMESTAMP)
                .addValue("nextVisitNote", report.nextVisitNote());
        UUID reportId = jdbcTemplate.queryForObject(sql, parameters, UUID.class);
        if (reportId == null) {
            throw new DataRetrievalFailureException("저장된 동행 리포트 ID를 확인할 수 없습니다.");
        }
        return findReportBySessionId(sessionId)
                .orElseThrow(() -> new DataRetrievalFailureException(
                        "저장된 동행 리포트를 확인할 수 없습니다."));
    }

    private Optional<SessionRecord> querySession(String sql, MapSqlParameterSource parameters) {
        return jdbcTemplate.query(sql, parameters, sessionMapper)
                .stream()
                .findFirst();
    }

    private Optional<ReportRecord> queryReport(String sql, MapSqlParameterSource parameters) {
        return jdbcTemplate.query(sql, parameters, REPORT_MAPPER)
                .stream()
                .findFirst();
    }

    private SessionRecord mapSession(ResultSet resultSet) throws SQLException {
        String snapshotJson = resultSet.getString("guide_steps_snapshot");
        GuideSnapshotRecord guideSnapshot = new GuideSnapshotRecord(
                resultSet.getObject("guide_id", UUID.class),
                nullableLong(resultSet, "guide_revision"),
                nullableInteger(resultSet, "guide_step_contract_version"),
                resultSet.getString("guide_snapshot_source"),
                snapshotJson != null,
                parseGuideSteps(snapshotJson));
        return new SessionRecord(
                resultSet.getObject("id", UUID.class),
                resultSet.getString("firestore_id"),
                resultSet.getObject("appointment_request_id", UUID.class),
                resultSet.getObject("manager_user_id", UUID.class),
                resultSet.getObject("patient_user_id", UUID.class),
                resultSet.getObject("guardian_user_id", UUID.class),
                resultSet.getInt("current_step_order"),
                resultSet.getInt("total_step_count"),
                guideSnapshot,
                resultSet.getString("current_status"),
                resultSet.getString("guardian_update"),
                resultSet.getString("location_summary"),
                resultSet.getString("field_photo_note"),
                resultSet.getString("medication_note"),
                resultSet.getString("pharmacy_summary"),
                resultSet.getBoolean("pre_consultation_confirmed"),
                resultSet.getBoolean("prescription_collected"),
                resultSet.getBoolean("pharmacy_completed"),
                resultSet.getBoolean("medication_guidance_completed"),
                resultSet.getBoolean("live_location_sharing_active"),
                instant(resultSet, "live_location_sharing_started_at"),
                resultSet.getString("location_alert_stage"),
                instant(resultSet, "location_alert_sent_at"),
                resultSet.getLong("version"),
                instant(resultSet, "started_at"),
                instant(resultSet, "completed_at"),
                instant(resultSet, "canceled_at"),
                instant(resultSet, "care_ended_at"),
                resultSet.getString("manager_journal"),
                resultSet.getString("report_generation_status"),
                resultSet.getInt("report_generation_attempts"),
                resultSet.getString("report_generation_last_error"),
                instant(resultSet, "report_generation_updated_at"),
                parseArtifacts(resultSet.getString("artifacts_json")));
    }

    private static List<ArtifactRecord> parseArtifacts(String artifactsJson) throws SQLException {
        if (artifactsJson == null || artifactsJson.isBlank()) {
            return List.of();
        }
        try {
            JsonNode root = new ObjectMapper().readTree(artifactsJson);
            if (root == null || !root.isArray()) {
                return List.of();
            }
            List<ArtifactRecord> artifacts = new ArrayList<>(root.size());
            for (JsonNode artifact : root) {
                artifacts.add(new ArtifactRecord(
                        UUID.fromString(artifact.path("id").asText()),
                        artifact.path("purpose").asText(),
                        artifact.path("fileName").asText(),
                        artifact.path("contentType").asText(),
                        artifact.path("sizeBytes").asLong(),
                        java.time.Instant.parse(artifact.path("createdAt").asText())));
            }
            return List.copyOf(artifacts);
        } catch (RuntimeException | JsonProcessingException exception) {
            throw new SQLException("동행 첨부 메타데이터 JSON을 읽을 수 없습니다.", exception);
        }
    }

    private List<GuideStepRecord> parseGuideSteps(String snapshotJson) throws SQLException {
        if (snapshotJson == null) {
            return List.of();
        }
        try {
            JsonNode root = objectMapper.readTree(snapshotJson);
            if (root == null || !root.isArray()) {
                return List.of();
            }
            List<GuideStepRecord> steps = new ArrayList<>(root.size());
            for (JsonNode step : root) {
                steps.add(new GuideStepRecord(
                        text(step, "code"),
                        integer(step, "order"),
                        text(step, "title"),
                        text(step, "description"),
                        text(step, "videoAssetId"),
                        text(step, "videoAssetVersion"),
                        text(step, "videoFallbackText")));
            }
            return List.copyOf(steps);
        } catch (JsonProcessingException exception) {
            throw new SQLException("동행 가이드 snapshot JSON을 읽을 수 없습니다.", exception);
        }
    }

    private String text(JsonNode node, String field) {
        if (node == null || !node.isObject()) {
            return null;
        }
        JsonNode value = node.get(field);
        return value != null && value.isTextual() ? value.textValue() : null;
    }

    private int integer(JsonNode node, String field) {
        if (node == null || !node.isObject()) {
            return 0;
        }
        JsonNode value = node.get(field);
        return value != null && value.canConvertToInt() ? value.intValue() : 0;
    }

    private static Long nullableLong(ResultSet resultSet, String column) throws SQLException {
        Number value = (Number) resultSet.getObject(column);
        return value == null ? null : value.longValue();
    }

    private static Integer nullableInteger(ResultSet resultSet, String column) throws SQLException {
        Number value = (Number) resultSet.getObject(column);
        return value == null ? null : value.intValue();
    }

    private static ReportRecord mapReport(ResultSet resultSet) throws SQLException {
        return new ReportRecord(
                resultSet.getObject("id", UUID.class),
                resultSet.getString("firestore_id"),
                resultSet.getObject("companion_session_id", UUID.class),
                resultSet.getString("summary"),
                resultSet.getString("treatment_notes"),
                resultSet.getString("medication_notes"),
                resultSet.getString("medication_name"),
                resultSet.getString("medication_change_summary"),
                resultSet.getString("medication_schedule_note"),
                resultSet.getString("medication_comparison_decision_code"),
                resultSet.getString("medication_comparison_note"),
                instant(resultSet, "next_visit_at"),
                resultSet.getString("next_visit_note"),
                resultSet.getLong("version"));
    }

    private static java.time.Instant instant(ResultSet resultSet, String column) throws SQLException {
        Timestamp timestamp = resultSet.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }
}
