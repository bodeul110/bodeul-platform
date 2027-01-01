package com.bodeul.core.appointment;

import java.math.BigDecimal;
import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Profile(PreviewPaymentService.PROFILES)
@ConditionalOnProperty(name = {PreviewPaymentService.PROPERTY, PreviewCareDetailsService.PROPERTY}, havingValue = "true")
class PreviewManagerRepository {
    record Summary(String displayName, String introduction, Integer completedCount, BigDecimal temperature,
                   Long version) {}

    private final JdbcTemplate jdbc;

    PreviewManagerRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    boolean available() {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select to_regprocedure('bodeul.read_preview_manager_profile(uuid,uuid,uuid)') is not null
                   and to_regprocedure('bodeul.write_preview_manager_intro(uuid,bigint,text)') is not null
                   and to_regprocedure('bodeul.filtered_preview_matches(uuid,text,integer,integer)') is not null
                """, Boolean.class));
    }

    Summary read(UUID actor, UUID appointment, UUID manager) {
        return jdbc.query("select * from bodeul.read_preview_manager_profile(?, ?, ?)", (rs, n) ->
                new Summary(rs.getString("display_name"), rs.getString("introduction"),
                        rs.getObject("completed_count", Integer.class), rs.getBigDecimal("temperature"),
                        rs.getObject("version", Long.class)), actor, appointment, manager)
                .stream().findFirst().orElseThrow(AppointmentException::permissionDenied);
    }

    @Transactional
    public Summary write(UUID manager, long version, String introduction) {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("select bodeul.write_preview_manager_intro(?, ?, ?)",
                Boolean.class, manager, version, introduction))) {
            throw AppointmentException.profileVersionConflict();
        }
        return read(manager, null, manager);
    }
}
