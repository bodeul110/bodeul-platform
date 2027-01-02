package com.bodeul.core.appointment;

import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Profile(PreviewPaymentService.PROFILES)
@ConditionalOnProperty(name = {PreviewPaymentService.PROPERTY, PreviewCareDetailsService.PROPERTY,
        "bodeul.manager-matching.enabled"}, havingValue = "true")
class PreviewPayoutRepository {
    record Wallet(long revision, String bank, List<Withdrawal> history) {
        @Override public String toString() { return "Wallet[모의 정산 비공개]"; }
    }
    record Withdrawal(long amount, String bank, long requestedAt, long confirmedAt) {
        @Override public String toString() { return "Withdrawal[모의 출금 비공개]"; }
    }
    private record Line(long revision, String bank, Withdrawal withdrawal) {}

    private final JdbcTemplate jdbc;

    PreviewPayoutRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private void requireAvailable() {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("""
                select to_regprocedure('bodeul.read_preview_payout_wallet(uuid)') is not null
                   and to_regprocedure('bodeul.save_preview_payout(uuid,bigint,text,bigint)') is not null
                """, Boolean.class))) throw AppointmentException.payoutUnavailable();
    }

    Wallet read(UUID manager) {
        requireAvailable();
        return wallet(manager);
    }

    @Transactional
    public Wallet save(UUID manager, long revision, String bank, long amount) {
        requireAvailable();
        if (!Boolean.TRUE.equals(jdbc.queryForObject("select bodeul.save_preview_payout(?,?,?,?)",
                Boolean.class, manager, revision, bank, amount))) throw AppointmentException.payoutConflict();
        return wallet(manager);
    }

    private Wallet wallet(UUID manager) {
        List<Line> rows = jdbc.query("select * from bodeul.read_preview_payout_wallet(?)", (rs, n) -> {
            Timestamp request = rs.getTimestamp("requested_at");
            Timestamp confirmation = rs.getTimestamp("confirmed_at");
            return new Line(rs.getLong("revision"), rs.getString("bank"), request == null ? null
                    : new Withdrawal(rs.getLong("amount"), rs.getString("request_bank"),
                            request.getTime(), confirmation == null ? 0 : confirmation.getTime()));
        }, manager);
        if (rows.isEmpty()) throw AppointmentException.matchingForbidden();
        return new Wallet(rows.getFirst().revision(), rows.getFirst().bank(),
                rows.stream().map(Line::withdrawal).filter(java.util.Objects::nonNull).toList());
    }
}
