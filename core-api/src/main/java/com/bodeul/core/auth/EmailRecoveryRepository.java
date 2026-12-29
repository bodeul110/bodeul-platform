package com.bodeul.core.auth;

import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;

final class EmailRecoveryRepository {
    private final JdbcTemplate jdbc;

    EmailRecoveryRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    boolean reserve(UUID session, byte[] addressTag) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select bodeul.reserve_email_recovery(?, ?)",
                Boolean.class, session, addressTag));
    }

    void activate(UUID session, byte[] codeTag, byte[] accountTag) {
        jdbc.queryForObject("select bodeul.activate_email_recovery(?, ?, ?)",
                Object.class, session, codeTag, accountTag);
    }

    String consume(UUID session, byte[] addressTag, byte[] codeTag) {
        return jdbc.queryForObject("select bodeul.consume_email_recovery(?, ?, ?)",
                String.class, session, addressTag, codeTag);
    }
}
