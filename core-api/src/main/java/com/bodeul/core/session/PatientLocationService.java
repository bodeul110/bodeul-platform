package com.bodeul.core.session;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@Profile(PatientLocationService.PROFILES)
@ConditionalOnProperty(name = PatientLocationService.PROPERTY, havingValue = "true")
@EnableScheduling
class PatientLocationService {
    static final String PROFILES = "database & preview & !production";
    static final String PROPERTY = "bodeul.patient-location-preview.enabled";

    private final JdbcTemplate db;

    PatientLocationService(JdbcTemplate db, @Value("${FIREBASE_PROJECT_ID:}") String project,
            @Value("${bodeul.app-check.project-number:}") String projectNumber,
            @Value("${bodeul.session.legacy-manager-location-enabled:false}") boolean legacyManagerLocation) {
        if (!"bodeul-dev".equals(project) || !"533563500316".equals(projectNumber)) {
            throw new IllegalStateException("개발 Firebase에서만 환자 위치를 공유할 수 있습니다.");
        }
        if (legacyManagerLocation) {
            throw new IllegalStateException("매니저 위치 공유와 환자 위치 공유는 동시에 켤 수 없습니다.");
        }
        this.db = db;
    }

    State read(AppUser actor, UUID sessionId) {
        return request("READ", actor, sessionId, null, null, null, null);
    }

    State start(AppUser actor, UUID sessionId, boolean consent) {
        if (!consent) {
            throw CompanionSessionException.invalidRequest("위치 공유를 시작하려면 본인 동의가 필요합니다.");
        }
        return request("START", actor, sessionId, null, null, null, null);
    }

    State stop(AppUser actor, UUID sessionId) {
        return request("STOP", actor, sessionId, null, null, null, null);
    }

    State record(AppUser actor, UUID sessionId, UUID shareId, Double latitude, Double longitude, Instant capturedAt) {
        if (shareId == null || latitude == null || longitude == null || capturedAt == null
                || !Double.isFinite(latitude) || !Double.isFinite(longitude)
                || Math.abs(latitude) > 90 || Math.abs(longitude) > 180
                || capturedAt.isBefore(Instant.now().minusSeconds(60))
                || capturedAt.isAfter(Instant.now().plusSeconds(5))) {
            throw invalidPoint();
        }
        return request("POINT", actor, sessionId, shareId, latitude, longitude, Timestamp.from(capturedAt));
    }

    // 인스턴스가 쉬는 동안에도 DB 함수 자체에서 만료를 판정한다.
    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    void purgeExpired() {
        db.execute("select bodeul.expire_patient_location_shares()");
    }

    private State request(String operation, AppUser actor, UUID sessionId, UUID shareId,
            Double latitude, Double longitude, Timestamp capturedAt) {
        if (actor == null || (actor.role() != AppUserRole.PATIENT
                && !(actor.role() == AppUserRole.GUARDIAN && operation.equals("READ")))) {
            throw CompanionSessionException.permissionDenied();
        }
        return db.queryForObject("""
                select * from bodeul.patient_location_preview(?,?::uuid,?::uuid,?::uuid,
                    ?::double precision,?::double precision,?::timestamptz)
                """, (row, index) -> switch (row.getString("decision")) {
                    case "OK" -> new State(row.getBoolean("sharing"), row.getObject("share_id", UUID.class),
                            row.getObject("latitude", Double.class), row.getObject("longitude", Double.class),
                            asInstant(row.getTimestamp("captured_at")), asInstant(row.getTimestamp("expires_at")));
                    case "CONFLICT" -> throw CompanionSessionException.stateConflict();
                    case "INVALID" -> throw invalidPoint();
                    default -> throw CompanionSessionException.permissionDenied();
                }, operation, actor.id(), sessionId, shareId, latitude, longitude, capturedAt);
    }

    private static Instant asInstant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static CompanionSessionException invalidPoint() {
        return CompanionSessionException.invalidRequest("최근에 확인한 위치와 시각이 필요합니다.");
    }

    record State(boolean sharing, UUID shareId, Double latitude, Double longitude,
                 Instant capturedAt, Instant expiresAt) { }
}
