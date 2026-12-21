package com.bodeul.core.appointment;

import java.sql.SQLException;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@Profile("database")
class ManagerMatchRepository {
    private static final DateTimeFormatter SEOUL = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm")
            .withZone(ZoneId.of("Asia/Seoul"));
    private final JdbcTemplate jdbc;

    ManagerMatchRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    List<ManagerMatchService.Offer> list(UUID manager) {
        return jdbc.query("""
                select appointment_id, version, hospital_name, appointment_at, hospital_appointment_at
                from bodeul.manager_match_offers(?)
                order by appointment_at, appointment_id limit 100
                """, (rs, n) -> {
            var hospitalTime = rs.getTimestamp("hospital_appointment_at");
            return new ManagerMatchService.Offer(rs.getObject("appointment_id", UUID.class),
                    rs.getLong("version"), rs.getString("hospital_name"),
                    SEOUL.format(rs.getTimestamp("appointment_at").toInstant()),
                    hospitalTime == null ? null : SEOUL.format(hospitalTime.toInstant()));
        }, manager);
    }

    UUID claim(UUID appointment, UUID manager, long version) {
        try {
            return jdbc.queryForObject("select bodeul.claim_manager_match(?, ?, ?)",
                    UUID.class, appointment, manager, version);
        } catch (DataAccessException error) {
            if (!(error.getMostSpecificCause() instanceof SQLException sql) || sql.getSQLState() == null) throw error;
            throw switch (sql.getSQLState()) {
                case "P0003" -> AppointmentException.matchTaken();
                case "P0002", "23505" -> AppointmentException.matchUnavailable();
                case "40001" -> AppointmentException.versionConflict();
                case "42501" -> AppointmentException.matchingForbidden();
                default -> error;
            };
        }
    }
}
