package com.bodeul.core.appointment;

import java.util.List;
import java.util.UUID;

import com.bodeul.core.appointment.PreviewQualificationService.Item;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Profile(PreviewPaymentService.PROFILES)
@ConditionalOnProperty(name = {PreviewPaymentService.PROPERTY, PreviewCareDetailsService.PROPERTY,
        "bodeul.manager-matching.enabled"}, havingValue = "true")
class PreviewQualificationRepository {
    private final JdbcTemplate jdbc;

    PreviewQualificationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private void requireAvailable() {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("""
                select to_regprocedure('bodeul.read_preview_qualifications(uuid)') is not null
                   and to_regprocedure('bodeul.write_preview_qualification(uuid,text,bigint,bytea)') is not null
                """, Boolean.class))) throw AppointmentException.qualificationUnavailable();
    }

    List<Item> read(UUID actor) {
        requireAvailable();
        return items(actor);
    }

    @Transactional
    public List<Item> write(UUID actor, String kind, long version, byte[] pixels, boolean publishOnApproval) {
        requireAvailable();
        if (publishOnApproval && !Boolean.TRUE.equals(jdbc.queryForObject(
                "select to_regprocedure('bodeul.submit_preview_badge(uuid,text,bigint,bytea)') is not null",
                Boolean.class))) throw AppointmentException.qualificationUnavailable();
        String sql = publishOnApproval ? "select bodeul.submit_preview_badge(?,?,?,?)"
                : "select bodeul.write_preview_qualification(?,?,?,?)";
        if (!Boolean.TRUE.equals(jdbc.queryForObject(sql,
                Boolean.class, actor, kind, version, pixels))) {
            throw AppointmentException.qualificationConflict();
        }
        return items(actor);
    }

    private List<Item> items(UUID actor) {
        return jdbc.query("select * from bodeul.read_preview_qualifications(?)",
                (rs, n) -> new Item(rs.getString("kind"), rs.getString("status"), rs.getLong("version"),
                        rs.getBytes("pixels"), rs.getTimestamp("updated_at").toInstant()), actor);
    }
}
