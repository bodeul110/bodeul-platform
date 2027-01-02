package com.bodeul.core.account;

import java.util.Set;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/account/preview-choices")
@Profile("preview & database & !production")
@ConditionalOnProperty(name = "FIREBASE_PROJECT_ID", havingValue = "bodeul-dev")
public class PreviewMemberChoicesController {
    private static final Set<String> FIELDS = Set.of("collection", "promotions", "withdrawal");
    private static final Set<AppUserRole> MEMBERS = Set.of(
            AppUserRole.PATIENT, AppUserRole.GUARDIAN, AppUserRole.MANAGER);
    private final JdbcTemplate jdbc;

    PreviewMemberChoicesController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    public ResponseEntity<Snapshot> get(@AuthenticationPrincipal AppUser member) {
        if (!MEMBERS.contains(member.role())) return reject(403);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(snapshot(member.id()));
    }

    @PutMapping
    @Transactional
    public ResponseEntity<Snapshot> save(@AuthenticationPrincipal AppUser member, @RequestBody JsonNode input) {
        if (!MEMBERS.contains(member.role())) return reject(403);
        var version = input.path("revision");
        if (!input.isObject() || input.size() != 3 || !input.path("field").isTextual()
                || !FIELDS.contains(input.path("field").asText()) || !input.path("enabled").isBoolean()
                || !version.isIntegralNumber() || !version.canConvertToLong() || version.longValue() < 0
                || version.longValue() == Long.MAX_VALUE) return reject(400);
        boolean updated = Boolean.TRUE.equals(jdbc.queryForObject(
                "select bodeul.save_preview_member_choice(?,?,?,?)", Boolean.class,
                member.id(), version.longValue(), input.get("field").textValue(), input.get("enabled").booleanValue()));
        return updated ? get(member) : reject(409);
    }

    private Snapshot snapshot(UUID userId) {
        return jdbc.query("""
                select revision, optional_collection, promotions, withdrawal_requested_at is not null as pending
                  from bodeul.preview_member_choices where user_id = ?
                """, (rs, row) -> new Snapshot(rs.getLong("revision"), rs.getBoolean("optional_collection"),
                        rs.getBoolean("promotions"), rs.getBoolean("pending")), userId)
                .stream().findFirst().orElse(new Snapshot(0, false, false, false));
    }

    private ResponseEntity<Snapshot> reject(int status) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).build();
    }

    record Snapshot(long revision, boolean collection, boolean promotions, boolean withdrawalRequested) {}
}
