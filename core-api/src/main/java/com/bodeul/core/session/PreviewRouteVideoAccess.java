package com.bodeul.core.session;

import java.util.Map;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** 이전 가이드에 남은 자산이나 인계 전 담당자의 요청은 사용하지 않는다. */
@Repository
@Profile("preview & database & !production")
class PreviewRouteVideoAccess {
    private final NamedParameterJdbcTemplate jdbc;

    PreviewRouteVideoAccess(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    boolean permits(AppUser user, UUID sessionId, String id, String version) {
        if (user == null || user.role() != AppUserRole.MANAGER || user.id() == null) return false;
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (
                    select 1
                    from bodeul.companion_sessions s
                    join bodeul.appointment_requests a
                      on a.id = s.appointment_request_id and a.manager_user_id = s.manager_user_id
                    join bodeul.hospital_guides g
                      on g.id = s.guide_id and g.revision = s.guide_revision
                    cross join lateral (select s.guide_steps_snapshot -> (s.current_step_order - 1) as step) snap
                    where s.id = :session and s.manager_user_id = :manager
                      and s.current_status in ('MEETING', 'WAITING')
                      and s.care_ended_at is null and s.canceled_at is null and s.completed_at is null
                      and a.status in ('MATCHED','IN_PROGRESS')
                      and replace(a.hospital_name, ' ', '') in ('서울대학교병원','서울대병원','서울대학교병원본관','서울대병원본관')
                      and replace(g.hospital_name, ' ', '') in ('서울대학교병원','서울대병원','서울대학교병원본관','서울대병원본관')
                      and replace(a.department_name, ' ', '') = '신경과'
                      and replace(g.department_name, ' ', '') = '신경과'
                      and s.current_step_order > 0
                      and snap.step = g.steps -> (s.current_step_order - 1)
                      and snap.step ->> 'code' in ('HOSPITAL_ROUTE','LEGACY_CORE_RECEPTION_PREPARATION')
                      and snap.step ->> 'order' = cast(s.current_step_order as text)
                      and snap.step ->> 'videoAssetId' = :id and snap.step ->> 'videoAssetVersion' = :version
                      and length(trim(snap.step ->> 'videoFallbackText')) > 0
                )
                """, Map.of("session", sessionId, "manager", user.id(), "id", id, "version", version), Boolean.class));
    }
}
