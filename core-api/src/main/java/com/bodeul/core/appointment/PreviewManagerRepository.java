package com.bodeul.core.appointment;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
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
                   Long version, byte[] portrait, List<String> badgeKinds) {
        Summary(String name, String intro, Integer count, BigDecimal temperature, Long version, byte[] portrait) {
            this(name, intro, count, temperature, version, portrait, List.of());
        }
        Summary(String name, String intro, Integer count, BigDecimal temperature, Long version) {
            this(name, intro, count, temperature, version, null);
        }
    }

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

    private boolean portraitsAvailable() {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select to_regprocedure('bodeul.read_preview_manager_portrait(uuid,uuid,uuid,boolean)') is not null
                   and to_regprocedure('bodeul.write_preview_manager_portrait(uuid,bigint,text,bytea)') is not null
                """, Boolean.class));
    }

    Summary read(UUID actor, UUID appointment, UUID manager) {
        // 구버전은 새 공개 항목을 추측하지 않는다. 사진·배지 모두 같은 SQL 시점의 동의만 인정한다.
        boolean badges = Boolean.TRUE.equals(jdbc.queryForObject(
                "select to_regprocedure('bodeul.read_preview_badged_profile(uuid,uuid,uuid)') is not null",
                Boolean.class));
        String sql = badges ? """
                select p.*, bodeul.read_preview_manager_portrait(a.u,a.r,a.m,false) portrait
                from (values (?::uuid,?::uuid,?::uuid)) as a(u,r,m)
                cross join lateral bodeul.read_preview_badged_profile(a.u,a.r,a.m) p
                """ : portraitsAvailable() ? """
                select p.*, bodeul.read_preview_manager_portrait(a.u,a.r,a.m,false) portrait
                from (values (?::uuid,?::uuid,?::uuid)) as a(u,r,m)
                cross join lateral bodeul.read_preview_manager_profile(a.u,a.r,a.m) p
                """ : "select p.*, null::bytea portrait from bodeul.read_preview_manager_profile(?,?,?) p";
        return jdbc.query(sql, (rs, n) ->
                new Summary(rs.getString("display_name"), rs.getString("introduction"),
                        rs.getObject("completed_count", Integer.class), rs.getBigDecimal("temperature"),
                        rs.getObject("version", Long.class), rs.getBytes("portrait"),
                        badges ? List.of((String[]) rs.getArray("badge_kinds").getArray()) : List.of()),
                        actor, appointment, manager)
                .stream().findFirst().orElseThrow(AppointmentException::permissionDenied);
    }

    Map<UUID, byte[]> chatPortraits(UUID actor, Map<UUID, UUID> rooms) {
        if (rooms.isEmpty() || !portraitsAvailable()) return Map.of();
        var ids = rooms.keySet().stream().map(UUID::toString).toList();
        var managers = rooms.values().stream().map(UUID::toString).toList();
        Map<UUID, byte[]> result = new HashMap<>();
        jdbc.query("""
                select room, bodeul.read_preview_manager_portrait(?,room,manager,true) portrait
                from unnest(?::uuid[],?::uuid[]) as t(room,manager)
                """, rs -> {
                    byte[] pixels = rs.getBytes("portrait");
                    if (pixels != null) result.put(rs.getObject("room", UUID.class), pixels);
                }, actor, "{" + String.join(",", ids) + "}", "{" + String.join(",", managers) + "}");
        return result;
    }

    @Transactional
    public Summary writePortrait(UUID manager, long version, String intro, byte[] portrait) {
        if (!portraitsAvailable()) throw AppointmentException.matchingUnavailable();
        if (!Boolean.TRUE.equals(jdbc.queryForObject("select bodeul.write_preview_manager_portrait(?,?,?,?)",
                Boolean.class, manager, version, intro, portrait))) {
            throw AppointmentException.profileVersionConflict();
        }
        return read(manager, null, manager);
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
