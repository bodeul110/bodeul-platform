package com.bodeul.core.appointment;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRole;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@Profile("database")
class JdbcAppointmentRepository implements AppointmentRepository, AppointmentNotificationSource {

    private static final String SELECT_COLUMNS = """
            select
                id,
                firestore_id,
                public_code,
                patient_user_id,
                guardian_user_id,
                manager_user_id,
                requester_user_id,
                requester_role,
                patient_name,
                patient_phone,
                patient_email,
                guardian_name,
                guardian_phone,
                guardian_email,
                hospital_name,
                department_name,
                hospital_latitude,
                hospital_longitude,
                appointment_at,
                %s as hospital_appointment_at,
                meeting_place,
                special_notes,
                patient_condition_summary,
                medication_summary,
                mobility_support_code,
                trip_type_code,
                manager_gender_preference_code,
                status,
                base_price,
                option_surcharge_price,
                coupon_discount_price,
                final_price,
                payment_method_code,
                coupon_code,
                payment_status_code,
                payment_approval_code,
                payment_approved_at,
                payment_provider_label,
                %s as preview_payment_until,
                version
            from bodeul.appointment_requests
            """;

    private static final String RETURNING_COLUMNS = SELECT_COLUMNS.substring(
            SELECT_COLUMNS.indexOf("select") + "select".length(),
            SELECT_COLUMNS.lastIndexOf("from bodeul.appointment_requests"));

    // 서버가 DB보다 먼저 배포될 수 있다. 목록의 모든 예약은 한 번의 조회로 같은 시점의 상태와 기한을 읽는다.
    private record Columns(boolean schedule, boolean previewPayment) {
        String project(String sql) {
            return sql.formatted(schedule ? "hospital_appointment_at" : "null::timestamptz",
                    previewPayment ? "preview_payment_until" : "null::timestamptz");
        }
    }

    private Columns columns() {
        return jdbcTemplate.getJdbcTemplate().queryForObject("""
                select count(*) filter (where attname = 'hospital_appointment_at') > 0,
                       count(*) filter (where attname = 'preview_payment_until') > 0
                  from pg_catalog.pg_attribute where attrelid = 'bodeul.appointment_requests'::regclass
                   and not attisdropped
                """, (rs, n) -> new Columns(rs.getBoolean(1), rs.getBoolean(2)));
    }

    @Override
    public boolean hasHospitalTime() {
        return columns().schedule();
    }

    @Override
    public boolean hasMatchGuide(String hospital, String department) {
        // 매니저 목록(V38)에서 사용하는 병원·진료과 조합 및 단계 계약과 일치해야 한다.
        return Boolean.TRUE.equals(jdbcTemplate.getJdbcTemplate().queryForObject("""
                select exists (
                    select 1 from bodeul.hospital_guides
                     where hospital_name = ? and department_name = ?
                       and step_contract_version = 1 and jsonb_array_length(steps) > 0
                )
                """, Boolean.class, hospital, department));
    }

    @Override
    public boolean hasPreviewMatchingGender(String gender) {
        return Boolean.TRUE.equals(jdbcTemplate.getJdbcTemplate().queryForObject(
                "select bodeul.has_preview_matching_gender(?)", Boolean.class, gender));
    }

    private String selectColumns() {
        return columns().project(SELECT_COLUMNS);
    }

    private Columns checkSchedule(AppointmentMutation mutation) {
        Columns columns = columns();
        if (!columns.schedule() && mutation.hospitalAppointmentAt() != null) {
            throw AppointmentException.scheduleUnavailable();
        }
        if (!columns.previewPayment() && "PREVIEW_MATCHING".equals(mutation.paymentStatusCode())) {
            throw AppointmentException.matchingUnavailable();
        }
        return columns;
    }

    private static final RowMapper<AppointmentRecord> ROW_MAPPER =
            (resultSet, rowNumber) -> mapAppointment(resultSet);
    private static final String FOLLOW_UP_COLUMNS = """
            appointment_request_id,
            review_rating_code,
            review_saved_at,
            settlement_follow_up_status,
            settlement_follow_up_note,
            settlement_follow_up_saved_at,
            support_escalation_status,
            support_escalated_at,
            version
            """;
    private static final String REVIEW_STARS = "review_kindness, review_professionalism, review_communication";
    private static final String EMPTY_STARS =
            "null::smallint as review_kindness, null::smallint as review_professionalism, "
                    + "null::smallint as review_communication";

    // 이전 스키마에서도 종합 평가·정산 조회와 수정이 계속 가능해야 한다.
    private String followUpColumns(boolean writingStars) {
        boolean available = Boolean.TRUE.equals(jdbcTemplate.getJdbcTemplate().queryForObject("""
                select count(*) = 3 from pg_catalog.pg_attribute
                where attrelid = 'bodeul.appointment_follow_ups'::regclass and not attisdropped
                  and attname in ('review_kindness', 'review_professionalism', 'review_communication')
                """, Boolean.class));
        if (writingStars && !available) throw AppointmentException.reviewStarsUnavailable();
        return FOLLOW_UP_COLUMNS + ", " + (available ? REVIEW_STARS : EMPTY_STARS);
    }

    private static final RowMapper<AppointmentFollowUpRecord> FOLLOW_UP_ROW_MAPPER =
            (resultSet, rowNumber) -> mapFollowUp(resultSet);

    private final NamedParameterJdbcTemplate jdbcTemplate;

    JdbcAppointmentRepository(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    private static String participantColumn(AppUserRole role) {
        return switch (role) {
            case PATIENT -> "patient_user_id";
            case GUARDIAN -> "guardian_user_id";
            case MANAGER -> "manager_user_id";
            default -> throw new IllegalArgumentException("지원하지 않는 예약 조회 역할입니다.");
        };
    }

    @Override
    public List<AppointmentNotificationSource.Facts> findForInbox(UUID userId, AppUserRole role) {
        String deadline = columns().previewPayment() ? "a.preview_payment_until" : "null::timestamptz";
        String pending = role == AppUserRole.PATIENT
                ? "or (a.payment_status_code='PREVIEW_DEPOSIT_DUE' or (a.payment_status_code='PREVIEW_MATCHING'"
                    + " and " + deadline + " <= now()))"
                : "";
        // 다른 매니저에게 넘어간 동행의 기록과 개인정보 열은 읽지 않는다.
        return jdbcTemplate.query("""
                select a.id, a.patient_user_id, a.guardian_user_id, a.manager_user_id, a.appointment_at,
                       a.status, a.updated_at, a.payment_status_code, %s as preview_until,
                       s.created_at as matched_at, s.started_at, s.canceled_at, s.care_ended_at, s.completed_at
                  from bodeul.appointment_requests a
                  left join bodeul.companion_sessions s on s.appointment_request_id = a.id
                       and s.manager_user_id = a.manager_user_id
                 where a.%s = :userId
                   and (a.status <> 'REQUESTED' %s)
                 order by greatest(a.updated_at, s.created_at, s.started_at, s.canceled_at,
                                   s.care_ended_at, s.completed_at) desc, a.id
                 limit 100
                """.formatted(deadline, participantColumn(role), pending), new MapSqlParameterSource("userId", userId),
                (rs, index) -> new AppointmentNotificationSource.Facts(
                        rs.getObject("id", UUID.class), rs.getObject("patient_user_id", UUID.class),
                        rs.getObject("guardian_user_id", UUID.class), rs.getObject("manager_user_id", UUID.class),
                        nullableInstant(rs, "appointment_at"), rs.getString("status"), nullableInstant(rs, "updated_at"),
                        rs.getString("payment_status_code"), nullableInstant(rs, "preview_until"),
                        nullableInstant(rs, "matched_at"), nullableInstant(rs, "started_at"),
                        nullableInstant(rs, "canceled_at"), nullableInstant(rs, "care_ended_at"),
                        nullableInstant(rs, "completed_at")));
    }

    @Override
    public List<AppointmentNotificationSource.Released> releasedForPatient(UUID patientId) {
        if (!Boolean.TRUE.equals(jdbcTemplate.getJdbcTemplate().queryForObject(
                "select to_regprocedure('bodeul.patient_match_history(uuid)') is not null", Boolean.class))) {
            return List.of();
        }
        return jdbcTemplate.query("select * from bodeul.patient_match_history(:patient)", Map.of("patient", patientId),
                (rs, i) -> new AppointmentNotificationSource.Released(rs.getObject("appointment_id", UUID.class),
                        nullableInstant(rs, "appointment_at"), nullableInstant(rs, "matched_at"), nullableInstant(rs, "released_at")));
    }

    @Override
    public List<AppointmentRecord> findAllForParticipant(UUID userId, AppUserRole role) {
        return jdbcTemplate.query(
                selectColumns()
                        + "where " + participantColumn(role) + " = :userId "
                        + "order by appointment_at desc, created_at desc limit 100",
                new MapSqlParameterSource("userId", userId),
                ROW_MAPPER);
    }

    @Override
    public Optional<AppointmentRecord> findById(UUID appointmentId) {
        return queryOne(
                selectColumns() + "where id = :appointmentId limit 1",
                new MapSqlParameterSource("appointmentId", appointmentId));
    }

    @Override
    public Optional<AppointmentRecord> findByClientRequestId(
            UUID requesterUserId,
            UUID clientRequestId) {
        return queryOne(
                selectColumns()
                        + "where requester_user_id = :requesterUserId "
                        + "and client_request_id = :clientRequestId limit 1",
                new MapSqlParameterSource()
                        .addValue("requesterUserId", requesterUserId)
                        .addValue("clientRequestId", clientRequestId));
    }

    @Override
    public Optional<String> findCreateRequestFingerprint(UUID appointmentId) {
        List<String> fingerprints = jdbcTemplate.query(
                """
                select create_request_fingerprint
                from bodeul.appointment_requests
                where id = :appointmentId
                limit 1
                """,
                new MapSqlParameterSource("appointmentId", appointmentId),
                (resultSet, rowNumber) -> resultSet.getString("create_request_fingerprint"));
        return fingerprints.isEmpty()
                ? Optional.empty()
                : Optional.ofNullable(fingerprints.getFirst());
    }

    @Override
    public boolean hasCareEnded(UUID appointmentId) {
        String sql = """
                select exists (
                    select 1
                    from bodeul.companion_sessions session
                    where session.appointment_request_id = :appointmentId
                      and session.care_ended_at is not null
                )
                """;
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                sql,
                new MapSqlParameterSource("appointmentId", appointmentId),
                Boolean.class));
    }

    @Override
    public Optional<AppointmentRecord> insert(
            AppointmentMutation mutation,
            String publicCode,
            String createRequestFingerprint) {
        Columns columns = checkSchedule(mutation);
        boolean schedule = columns.schedule();
        String sql = """
                insert into bodeul.appointment_requests (
                    client_request_id,
                    create_request_fingerprint,
                    public_code,
                    patient_user_id,
                    guardian_user_id,
                    requester_user_id,
                    requester_role,
                    patient_name,
                    patient_phone,
                    patient_email,
                    guardian_name,
                    guardian_phone,
                    guardian_email,
                    requester_name,
                    requester_phone,
                    hospital_name,
                    department_name,
                    hospital_latitude,
                    hospital_longitude,
                    appointment_at,
                    %s
                    appointment_at_epoch_millis,
                    appointment_date_key,
                    meeting_place,
                    special_notes,
                    patient_condition_summary,
                    medication_summary,
                    mobility_support_code,
                    trip_type_code,
                    manager_gender_preference_code,
                    status,
                    base_price,
                    option_surcharge_price,
                    coupon_discount_price,
                    final_price,
                    payment_method_code,
                    coupon_code,
                    payment_status_code,
                    payment_approval_code,
                    payment_provider_label,
                    reminder_stages,
                    created_at,
                    updated_at
                ) values (
                    :clientRequestId,
                    :createRequestFingerprint,
                    :publicCode,
                    :patientUserId,
                    :guardianUserId,
                    :requesterUserId,
                    :requesterRole,
                    :patientName,
                    :patientPhone,
                    :patientEmail,
                    :guardianName,
                    :guardianPhone,
                    :guardianEmail,
                    :requesterName,
                    :requesterPhone,
                    :hospitalName,
                    :departmentName,
                    :hospitalLatitude,
                    :hospitalLongitude,
                    :appointmentAt,
                    %s
                    :appointmentAtEpochMillis,
                    :appointmentDateKey,
                    :meetingPlace,
                    :specialNotes,
                    :patientConditionSummary,
                    :medicationSummary,
                    :mobilitySupportCode,
                    :tripTypeCode,
                    :managerGenderPreferenceCode,
                    'REQUESTED',
                    :basePrice,
                    :optionSurchargePrice,
                    :couponDiscountPrice,
                    :finalPrice,
                    :paymentMethodCode,
                    :couponCode,
                    :paymentStatusCode,
                    '',
                    '',
                    '["D7", "D3", "D1"]'::jsonb,
                    now(),
                    now()
                )
                on conflict do nothing
                returning
                """.formatted(schedule ? "hospital_appointment_at," : "", schedule ? ":hospitalAppointmentAt," : "")
                + columns.project(RETURNING_COLUMNS);
        return queryOne(
                sql,
                parameters(mutation)
                        .addValue("publicCode", publicCode)
                        .addValue("createRequestFingerprint", createRequestFingerprint));
    }

    @Override
    public Optional<AppointmentRecord> update(
            UUID appointmentId,
            long expectedVersion,
            AppointmentMutation mutation) {
        Columns columns = checkSchedule(mutation);
        boolean schedule = columns.schedule();
        String sql = """
                update bodeul.appointment_requests
                set patient_user_id = :patientUserId,
                    guardian_user_id = :guardianUserId,
                    patient_name = :patientName,
                    patient_phone = :patientPhone,
                    patient_email = :patientEmail,
                    guardian_name = :guardianName,
                    guardian_phone = :guardianPhone,
                    guardian_email = :guardianEmail,
                    hospital_name = :hospitalName,
                    department_name = :departmentName,
                    hospital_latitude = :hospitalLatitude,
                    hospital_longitude = :hospitalLongitude,
                    appointment_at = :appointmentAt,
                    %s
                    appointment_at_epoch_millis = :appointmentAtEpochMillis,
                    appointment_date_key = :appointmentDateKey,
                    meeting_place = :meetingPlace,
                    special_notes = :specialNotes,
                    patient_condition_summary = :patientConditionSummary,
                    medication_summary = :medicationSummary,
                    mobility_support_code = :mobilitySupportCode,
                    trip_type_code = :tripTypeCode,
                    manager_gender_preference_code = :managerGenderPreferenceCode,
                    base_price = :basePrice,
                    option_surcharge_price = :optionSurchargePrice,
                    coupon_discount_price = :couponDiscountPrice,
                    final_price = :finalPrice,
                    payment_method_code = :paymentMethodCode,
                    coupon_code = :couponCode,
                    payment_status_code = case
                        when payment_method_code = 'BANK_TRANSFER' then payment_status_code
                        else :paymentStatusCode
                    end,
                    payment_approval_code = case
                        when payment_method_code = 'BANK_TRANSFER' then payment_approval_code
                        else ''
                    end,
                    payment_approved_at = case
                        when payment_method_code = 'BANK_TRANSFER' then payment_approved_at
                        else null
                    end,
                    payment_provider_label = case
                        when payment_method_code = 'BANK_TRANSFER' then payment_provider_label
                        else ''
                    end,
                    updated_at = now(),
                    version = version + 1
                where id = :appointmentId
                  and status = 'REQUESTED'
                  and version = :expectedVersion
                returning
                """.formatted(schedule
                        ? "hospital_appointment_at = coalesce(:hospitalAppointmentAt, hospital_appointment_at)," : "")
                + columns.project(RETURNING_COLUMNS);
        MapSqlParameterSource parameters = parameters(mutation)
                .addValue("appointmentId", appointmentId)
                .addValue("expectedVersion", expectedVersion);
        return queryOne(sql, parameters);
    }

    @Override
    public Optional<AppointmentRecord> updateInstructions(UUID appointmentId, UUID patientId,
            AppointmentService.UpdateInstructionsCommand command) {
        Columns columns = columns();
        // 수락과 전달사항 수정이 경합해도 이전 버전으로 배정 및 결제 정보를 바꾸지 않는다.
        String preview = columns.previewPayment()
                ? "or (payment_status_code = 'PREVIEW_MATCHING' and preview_payment_until > clock_timestamp())"
                : "";
        String sql = """
                update bodeul.appointment_requests
                set patient_condition_summary = :condition,
                    medication_summary = :medication,
                    special_notes = :notes,
                    updated_at = now(),
                    version = version + 1
                where id = :appointmentId and patient_user_id = :patientId
                  and status = 'REQUESTED' and manager_user_id is null
                  and version = :version and appointment_at > clock_timestamp()
                  and payment_status_code <> 'AWAITING_DEPOSIT'
                  and (left(payment_status_code, 8) <> 'PREVIEW_' %s)
                returning
                """.formatted(preview) + columns.project(RETURNING_COLUMNS);
        return queryOne(sql, new MapSqlParameterSource("appointmentId", appointmentId)
                .addValue("patientId", patientId).addValue("version", command.version())
                .addValue("condition", command.patientConditionSummary())
                .addValue("medication", command.medicationSummary())
                .addValue("notes", command.specialNotes()));
    }

    @Override
    public void recordCancellation(UUID appointmentId, UUID patientId, CancellationRequest request) {
        if (!hasCancellationSchema()) throw AppointmentException.matchingUnavailable();
        jdbcTemplate.getJdbcTemplate().queryForObject(
                "select bodeul.record_patient_cancellation(?, ?, ?, ?, ?)", Object.class,
                appointmentId, patientId, request.version(), request.reasonCode(), request.memo());
    }

    private boolean hasCancellationSchema() {
        return Boolean.TRUE.equals(jdbcTemplate.getJdbcTemplate().queryForObject(
                "select to_regprocedure('bodeul.read_appointment_cancellation(uuid,uuid)') is not null",
                Boolean.class));
    }

    @Override
    public Map<UUID, AppointmentService.CancellationView> cancellations(UUID readerId, List<UUID> appointmentIds) {
        if (appointmentIds.isEmpty() || !hasCancellationSchema()) return Map.of();
        Map<UUID, AppointmentService.CancellationView> results = new HashMap<>();
        jdbcTemplate.query("""
                select a.id, c.actor_role, c.reason_code, c.memo, c.canceled_at
                from bodeul.appointment_requests a
                cross join lateral bodeul.read_appointment_cancellation(a.id, :reader) c
                where a.id in (:ids)
                """, Map.of("reader", readerId, "ids", appointmentIds), rs -> {
            results.put(rs.getObject("id", UUID.class), new AppointmentService.CancellationView(
                    rs.getString("actor_role"), rs.getString("reason_code"), rs.getString("memo"),
                    rs.getTimestamp("canceled_at").toInstant().toString()));
        });
        return results;
    }

    @Override
    public Optional<AppointmentRecord> cancel(UUID appointmentId, long expectedVersion) {
        String sql = """
                update bodeul.appointment_requests
                set status = 'CANCELED',
                    updated_at = now(),
                    version = version + 1
                where id = :appointmentId
                  and (status = 'REQUESTED' or (status = 'MATCHED'
                    and (appointment_at at time zone 'Asia/Seoul')::date
                        > (statement_timestamp() at time zone 'Asia/Seoul')::date + 2))
                  and version = :expectedVersion
                """;
        int updated = jdbcTemplate.update(
                sql,
                new MapSqlParameterSource()
                        .addValue("appointmentId", appointmentId)
                        .addValue("expectedVersion", expectedVersion));
        return updated == 1 ? findById(appointmentId) : Optional.empty();
    }

    @Override
    public boolean cancelActiveSession(UUID appointmentId) {
        String sql = """
                update bodeul.companion_sessions
                set current_status = 'CANCELED',
                    canceled_at = now(),
                    updated_at = now(),
                    version = version + 1
                where appointment_request_id = :appointmentId
                  and current_status not in ('COMPLETED', 'CANCELED')
                """;
        return jdbcTemplate.update(
                sql,
                new MapSqlParameterSource("appointmentId", appointmentId)) == 1;
    }

    @Override
    public Optional<Instant> findCancellationBoundary(UUID appointmentId) {
        String sql = """
                select coalesce(session.canceled_at, appointment.updated_at) as care_ended_at
                from bodeul.appointment_requests appointment
                left join bodeul.companion_sessions session
                  on session.appointment_request_id = appointment.id
                where appointment.id = :appointmentId
                  and appointment.status = 'CANCELED'
                """;
        return jdbcTemplate.query(
                        sql,
                        new MapSqlParameterSource("appointmentId", appointmentId),
                        (resultSet, rowNumber) -> resultSet.getTimestamp("care_ended_at").toInstant())
                .stream()
                .findFirst();
    }

    @Override
    public Optional<AppointmentFollowUpRecord> findFollowUpByAppointmentId(UUID appointmentId) {
        String sql = "select " + followUpColumns(false)
                + " from bodeul.appointment_follow_ups "
                + "where appointment_request_id = :appointmentId limit 1";
        return queryFollowUp(
                sql,
                new MapSqlParameterSource("appointmentId", appointmentId));
    }

    @Override
    public Optional<AppointmentFollowUpRecord> insertFollowUp(
            AppointmentFollowUpMutation mutation) {
        boolean stars = mutation.reviewStars() != null;
        String sql = """
                insert into bodeul.appointment_follow_ups (
                    appointment_request_id,
                    %s
                    review_rating_code,
                    review_saved_by_user_id,
                    review_saved_at,
                    settlement_follow_up_status,
                    settlement_follow_up_note,
                    settlement_follow_up_saved_by_user_id,
                    settlement_follow_up_saved_at,
                    version,
                    updated_at
                ) values (
                    :appointmentId,
                    %s
                    coalesce(:reviewRatingCode, ''),
                    case when :reviewProvided then :actorUserId else null end,
                    case when :reviewProvided then now() else null end,
                    coalesce(:settlementStatus, ''),
                    coalesce(:settlementNote, ''),
                    case when :settlementProvided then :actorUserId else null end,
                    case when :settlementProvided then now() else null end,
                    1,
                    now()
                )
                on conflict (appointment_request_id) do nothing
                returning
                """.formatted(stars ? REVIEW_STARS + "," : "",
                        stars ? ":kindness, :professionalism, :communication," : "")
                + followUpColumns(stars);
        return queryFollowUp(sql, followUpParameters(mutation));
    }

    @Override
    public Optional<AppointmentFollowUpRecord> updateFollowUp(
            AppointmentFollowUpMutation mutation) {
        boolean stars = mutation.reviewStars() != null;
        String sql = """
                update bodeul.appointment_follow_ups
                set review_rating_code = coalesce(:reviewRatingCode, review_rating_code),
                    %s
                    review_saved_by_user_id = case
                        when not :reviewProvided then review_saved_by_user_id
                        else :actorUserId
                    end,
                    review_saved_at = case
                        when not :reviewProvided then review_saved_at
                        else now()
                    end,
                    settlement_follow_up_status = coalesce(
                        :settlementStatus,
                        settlement_follow_up_status
                    ),
                    settlement_follow_up_note = case
                        when not :settlementProvided then settlement_follow_up_note
                        else :settlementNote
                    end,
                    settlement_follow_up_saved_by_user_id = case
                        when not :settlementProvided then settlement_follow_up_saved_by_user_id
                        else :actorUserId
                    end,
                    settlement_follow_up_saved_at = case
                        when not :settlementProvided then settlement_follow_up_saved_at
                        else now()
                    end,
                    version = version + 1,
                    updated_at = now()
                where appointment_request_id = :appointmentId
                  and version = :expectedVersion
                returning
                """.formatted(stars
                        ? "review_kindness = :kindness, review_professionalism = :professionalism, "
                                + "review_communication = :communication,"
                        : "")
                + followUpColumns(stars);
        return queryFollowUp(sql, followUpParameters(mutation));
    }

    private Optional<AppointmentRecord> queryOne(String sql, MapSqlParameterSource parameters) {
        return jdbcTemplate.query(sql, parameters, ROW_MAPPER)
                .stream()
                .findFirst();
    }

    private Optional<AppointmentFollowUpRecord> queryFollowUp(
            String sql,
            MapSqlParameterSource parameters) {
        return jdbcTemplate.query(sql, parameters, FOLLOW_UP_ROW_MAPPER)
                .stream()
                .findFirst();
    }

    private MapSqlParameterSource parameters(AppointmentMutation mutation) {
        return new MapSqlParameterSource()
                .addValue("clientRequestId", mutation.clientRequestId())
                .addValue("patientUserId", mutation.patientUserId())
                .addValue("guardianUserId", mutation.guardianUserId())
                .addValue("requesterUserId", mutation.requesterUserId())
                .addValue("requesterRole", mutation.requesterRole().name())
                .addValue("patientName", mutation.patient().name())
                .addValue("patientPhone", mutation.patient().phone())
                .addValue("patientEmail", mutation.patient().email())
                .addValue("guardianName", mutation.guardian().name())
                .addValue("guardianPhone", mutation.guardian().phone())
                .addValue("guardianEmail", mutation.guardian().email())
                .addValue("requesterName", mutation.requester().name())
                .addValue("requesterPhone", mutation.requester().phone())
                .addValue("hospitalName", mutation.hospitalName())
                .addValue("departmentName", mutation.departmentName())
                .addValue("hospitalLatitude", mutation.hospitalLatitude())
                .addValue("hospitalLongitude", mutation.hospitalLongitude())
                .addValue("appointmentAt", Timestamp.from(mutation.appointmentAt()))
                .addValue("hospitalAppointmentAt", mutation.hospitalAppointmentAt() == null
                        ? null : Timestamp.from(mutation.hospitalAppointmentAt()))
                .addValue("appointmentAtEpochMillis", mutation.appointmentAtEpochMillis())
                .addValue("appointmentDateKey", mutation.appointmentDateKey())
                .addValue("meetingPlace", mutation.meetingPlace())
                .addValue("specialNotes", mutation.specialNotes())
                .addValue("patientConditionSummary", mutation.patientConditionSummary())
                .addValue("medicationSummary", mutation.medicationSummary())
                .addValue("mobilitySupportCode", mutation.mobilitySupportCode())
                .addValue("tripTypeCode", mutation.tripTypeCode())
                .addValue("managerGenderPreferenceCode", mutation.managerGenderPreferenceCode())
                .addValue("basePrice", mutation.basePrice())
                .addValue("optionSurchargePrice", mutation.optionSurchargePrice())
                .addValue("couponDiscountPrice", mutation.couponDiscountPrice())
                .addValue("finalPrice", mutation.finalPrice())
                .addValue("paymentMethodCode", mutation.paymentMethodCode())
                .addValue("couponCode", mutation.couponCode())
                .addValue("paymentStatusCode", mutation.paymentStatusCode());
    }

    private MapSqlParameterSource followUpParameters(AppointmentFollowUpMutation mutation) {
        return new MapSqlParameterSource()
                .addValue("appointmentId", mutation.appointmentId())
                .addValue("actorUserId", mutation.actorUserId())
                .addValue("expectedVersion", mutation.expectedVersion())
                .addValue("kindness", mutation.reviewStars() == null ? null : mutation.reviewStars().kindness())
                .addValue("professionalism", mutation.reviewStars() == null ? null : mutation.reviewStars().professionalism())
                .addValue("communication", mutation.reviewStars() == null ? null : mutation.reviewStars().communication())
                .addValue("reviewRatingCode", mutation.reviewRatingCode())
                // 항목별 별점만 남긴 경우에도 작성 환자와 시각을 함께 보존한다.
                .addValue("reviewProvided", mutation.reviewRatingCode() != null || mutation.reviewStars() != null)
                .addValue("settlementStatus", mutation.settlementStatus())
                .addValue("settlementNote", mutation.settlementNote())
                .addValue("settlementProvided", mutation.settlementStatus() != null);
    }

    private static AppointmentRecord mapAppointment(ResultSet resultSet) throws SQLException {
        return new AppointmentRecord(
                resultSet.getObject("id", UUID.class),
                resultSet.getString("firestore_id"),
                resultSet.getString("public_code"),
                resultSet.getObject("patient_user_id", UUID.class),
                resultSet.getObject("guardian_user_id", UUID.class),
                resultSet.getObject("manager_user_id", UUID.class),
                resultSet.getObject("requester_user_id", UUID.class),
                AppUserRole.valueOf(resultSet.getString("requester_role")),
                new ParticipantSnapshot(
                        resultSet.getString("patient_name"),
                        resultSet.getString("patient_phone"),
                        resultSet.getString("patient_email")),
                new ParticipantSnapshot(
                        resultSet.getString("guardian_name"),
                        resultSet.getString("guardian_phone"),
                        resultSet.getString("guardian_email")),
                resultSet.getString("hospital_name"),
                resultSet.getString("department_name"),
                resultSet.getDouble("hospital_latitude"),
                resultSet.getDouble("hospital_longitude"),
                resultSet.getTimestamp("appointment_at").toInstant(),
                nullableInstant(resultSet, "hospital_appointment_at"),
                resultSet.getString("meeting_place"),
                resultSet.getString("special_notes"),
                resultSet.getString("patient_condition_summary"),
                resultSet.getString("medication_summary"),
                resultSet.getString("mobility_support_code"),
                resultSet.getString("trip_type_code"),
                resultSet.getString("manager_gender_preference_code"),
                resultSet.getString("status"),
                resultSet.getInt("base_price"),
                resultSet.getInt("option_surcharge_price"),
                resultSet.getInt("coupon_discount_price"),
                resultSet.getInt("final_price"),
                resultSet.getString("payment_method_code"),
                resultSet.getString("coupon_code"),
                resultSet.getString("payment_status_code"),
                resultSet.getString("payment_approval_code"),
                nullableInstant(resultSet, "payment_approved_at"),
                resultSet.getString("payment_provider_label"),
                nullableInstant(resultSet, "preview_payment_until"),
                resultSet.getLong("version"));
    }

    private static AppointmentFollowUpRecord mapFollowUp(ResultSet resultSet) throws SQLException {
        return new AppointmentFollowUpRecord(
                resultSet.getObject("appointment_request_id", UUID.class),
                resultSet.getString("review_rating_code"),
                nullableInstant(resultSet, "review_saved_at"),
                resultSet.getString("settlement_follow_up_status"),
                resultSet.getString("settlement_follow_up_note"),
                nullableInstant(resultSet, "settlement_follow_up_saved_at"),
                resultSet.getString("support_escalation_status"),
                nullableInstant(resultSet, "support_escalated_at"),
                resultSet.getObject("review_kindness") == null ? null : new AppointmentService.ReviewStars(
                        resultSet.getInt("review_kindness"),
                        resultSet.getInt("review_professionalism"),
                        resultSet.getInt("review_communication")),
                resultSet.getLong("version"));
    }

    private static Instant nullableInstant(ResultSet resultSet, String column) throws SQLException {
        Timestamp timestamp = resultSet.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }
}
