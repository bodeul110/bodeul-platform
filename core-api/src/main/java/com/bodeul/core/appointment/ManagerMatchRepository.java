package com.bodeul.core.appointment;

import java.sql.SQLException;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@Profile("database")
class ManagerMatchRepository {
    private static final DateTimeFormatter SEOUL = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm")
            .withZone(ZoneId.of("Asia/Seoul"));
    private final JdbcTemplate jdbc;

    private final boolean previewEnabled;

    @Autowired
    ManagerMatchRepository(JdbcTemplate jdbc, Environment environment) {
        this.jdbc = jdbc;
        this.previewEnabled = environment.acceptsProfiles(Profiles.of(PreviewPaymentService.PROFILES))
                && "bodeul-dev".equals(environment.getProperty("FIREBASE_PROJECT_ID"))
                && environment.getProperty(PreviewPaymentService.PROPERTY, Boolean.class, false);
    }

    boolean previewAvailable() {
        return previewEnabled && Boolean.TRUE.equals(jdbc.queryForObject("""
                select to_regprocedure('bodeul.claim_match_with_preview(uuid,uuid,bigint)') is not null
                   and to_regprocedure('bodeul.confirm_preview_deposit(uuid,uuid,uuid,bigint,integer)') is not null
                """, Boolean.class));
    }

    List<ManagerMatchService.Offer> list(UUID manager) {
        String offers = previewAvailable()
                ? "bodeul.manager_match_candidates(?, true)" : "bodeul.manager_match_offers(?)";
        return queryOffers(offers, manager);
    }

    List<ManagerMatchService.Offer> filtered(UUID manager, String sex, Integer minAge, Integer maxAge) {
        return queryOffers("bodeul.filtered_preview_matches(?, ?, ?, ?)", manager, sex, minAge, maxAge);
    }

    private List<ManagerMatchService.Offer> queryOffers(String offers, Object... parameters) {
        return jdbc.query("""
                select appointment_id, version, hospital_name, appointment_at, hospital_appointment_at
                from %s
                order by appointment_at, appointment_id limit 100
                """.formatted(offers), (rs, n) -> {
            var hospitalTime = rs.getTimestamp("hospital_appointment_at");
            return new ManagerMatchService.Offer(rs.getObject("appointment_id", UUID.class),
                    rs.getLong("version"), rs.getString("hospital_name"),
                    SEOUL.format(rs.getTimestamp("appointment_at").toInstant()),
                    hospitalTime == null ? null : SEOUL.format(hospitalTime.toInstant()));
        }, parameters);
    }

    UUID claim(UUID appointment, UUID manager, long version) {
        String sql = previewAvailable()
                ? "select bodeul.claim_match_with_preview(?, ?, ?)" : "select bodeul.claim_manager_match(?, ?, ?)";
        return execute(sql, appointment, manager, version);
    }

    UUID previewManager(UUID appointment, UUID patient) {
        return jdbc.query("""
                select coalesce(preview_manager_id, manager_user_id) as manager_id
                  from bodeul.appointment_requests
                 where id = ? and patient_user_id = ? and requester_user_id = ?
                   and payment_method_code = 'BANK_TRANSFER'
                   and ((payment_status_code = 'PREVIEW_DEPOSIT_DUE' and status = 'REQUESTED'
                         and preview_payment_until > clock_timestamp() and preview_manager_id is not null)
                     or (payment_status_code = 'PREVIEW_DEPOSIT_SIMULATED' and status = 'MATCHED'
                         and manager_user_id is not null))
                """, (rs, n) -> rs.getObject("manager_id", UUID.class), appointment, patient, patient)
                .stream().findFirst().orElseThrow(AppointmentException::notFound);
    }

    void confirmPreviewDeposit(UUID appointment, UUID patient, UUID manager, long version, int amount) {
        UUID session = execute("select bodeul.confirm_preview_deposit(?, ?, ?, ?, ?)",
                appointment, patient, manager, version, amount);
        if (session == null) throw AppointmentException.stateConflict();
    }

    void release(UUID appointment, UUID manager, CancellationRequest request) {
        try {
            jdbc.queryForObject("select bodeul.release_manager_match(?, ?, ?, ?, ?)", Object.class,
                    appointment, manager, request.version(), request.reasonCode(), request.memo());
        } catch (DataAccessException error) {
            throw matchError(error);
        }
    }

    private UUID execute(String statement, Object... params) {
        try {
            return jdbc.queryForObject(statement, UUID.class, params);
        } catch (DataAccessException error) {
            throw matchError(error);
        }
    }

    private RuntimeException matchError(DataAccessException error) {
        if (!(error.getMostSpecificCause() instanceof SQLException sql) || sql.getSQLState() == null) return error;
        return switch (sql.getSQLState()) {
            case "P0003" -> AppointmentException.matchTaken();
            case "P0002", "23505" -> AppointmentException.matchUnavailable();
            case "40001" -> AppointmentException.versionConflict();
            case "42501" -> AppointmentException.matchingForbidden();
            case "42883" -> AppointmentException.matchingUnavailable();
            default -> error;
        };
    }
}
