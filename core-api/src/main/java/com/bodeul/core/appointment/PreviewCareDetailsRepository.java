package com.bodeul.core.appointment;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.bodeul.core.appointment.AppointmentService.AppointmentView;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;

@Repository
@Profile(PreviewPaymentService.PROFILES)
@ConditionalOnProperty(name = {PreviewPaymentService.PROPERTY, PreviewCareDetailsService.PROPERTY}, havingValue = "true")
class PreviewCareDetailsRepository {
    private final JdbcTemplate jdbc;

    PreviewCareDetailsRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    boolean available() {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select to_regprocedure('bodeul.read_preview_care_details(uuid,uuid,bigint)') is not null
                   and to_regprocedure('bodeul.write_preview_care_details(boolean,uuid,uuid,bigint,text,integer,integer,integer,text[],text)') is not null
                """, Boolean.class));
    }

    boolean guardianPreviewAvailable() {
        return available() && Boolean.TRUE.equals(jdbc.queryForObject(
                "select to_regprocedure('bodeul.guard_approved_preview_booking()') is not null", Boolean.class));
    }

    Optional<PreviewCareDetails> read(AppointmentView appointment, UUID userId) {
        return jdbc.query("select * from bodeul.read_preview_care_details(?, ?, ?)", (rs, n) ->
                new PreviewCareDetails(rs.getString("sex"), rs.getInt("age"), rs.getInt("height_cm"),
                        rs.getInt("weight_kg"), List.of((String[]) rs.getArray("questions").getArray()),
                        rs.getString("emergency_phone")), appointment.id(), userId, appointment.version())
                .stream().findFirst();
    }

    void insert(AppointmentRepository.AppointmentRecord appointment, UUID patientId, PreviewCareDetails care) {
        write(true, appointment.id(), patientId, appointment.version(), care);
    }

    void update(AppointmentView appointment, UUID patientId, PreviewCareDetails care) {
        write(false, appointment.id(), patientId, appointment.version(), care);
    }

    private void write(boolean create, UUID appointmentId, UUID patientId, long version, PreviewCareDetails care) {
        Boolean written = jdbc.queryForObject(
                "select bodeul.write_preview_care_details(?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", Boolean.class,
                create, appointmentId, patientId, version, care.sex(), care.age(), care.heightCm(), care.weightKg(),
                new SqlArrayValue("text", care.questions().toArray()), care.emergencyPhone());
        if (!Boolean.TRUE.equals(written)) throw AppointmentException.stateConflict();
    }
}
