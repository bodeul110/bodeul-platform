package com.bodeul.core.voice;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdbcVoiceAnalysisJobRepositoryTests {

    private static final UUID JOB_ID = UUID.fromString("0d9f6c0e-3b0e-4d9c-9a51-6c6a3f1b2a10");

    private final NamedParameterJdbcTemplate jdbcTemplate = mock(NamedParameterJdbcTemplate.class);
    private final JdbcVoiceAnalysisJobRepository repository = new JdbcVoiceAnalysisJobRepository(jdbcTemplate);

    @Test
    @SuppressWarnings("unchecked")
    void claimRequeuesExpiredLeasesPurgesExpiredResultsThenLocksOneWaitingJob() {
        when(jdbcTemplate.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of());

        assertThat(repository.claim("macmini-1", Duration.ofMinutes(60), 3)).isEmpty();

        ArgumentCaptor<String> updates = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<MapSqlParameterSource> updateParameters =
                ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbcTemplate, times(2)).update(updates.capture(), updateParameters.capture());
        assertThat(updates.getAllValues().get(0))
                .contains("where status = 'PROCESSING'", "lease_expires_at <= now()",
                        "when attempt >= :maxAttempts then 'FAILED' else 'QUEUED'", "'lease_expired'");
        assertThat(updateParameters.getAllValues().get(0).getValue("maxAttempts")).isEqualTo(3);
        assertThat(updates.getAllValues().get(1))
                .contains("set result = null", "purged_at = now()", "expires_at <= now()",
                        "status <> 'PROCESSING'");

        ArgumentCaptor<String> claim = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<MapSqlParameterSource> claimParameters =
                ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbcTemplate).query(claim.capture(), claimParameters.capture(), any(RowMapper.class));
        assertThat(claim.getValue())
                .contains("attempt = draft.attempt + 1", "candidate.status = 'QUEUED'",
                        "candidate.expires_at > now()", "order by candidate.queued_at",
                        "limit 1", "for update skip locked");
        assertThat(claimParameters.getValue().getValue("workerId")).isEqualTo("macmini-1");
        assertThat(claimParameters.getValue().getValue("leaseSeconds")).isEqualTo(3600L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void resultIsAcceptedOnlyForTheCurrentAttemptWithinTheLease() {
        when(jdbcTemplate.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of("voice-report-drafts/a.m4a"));

        VoiceAnalysisJobRepository.Settlement settlement = repository.complete(JOB_ID, 2, "{}");

        assertThat(settlement.outcome()).isEqualTo(VoiceAnalysisJobRepository.Outcome.ACCEPTED);
        assertThat(settlement.finished()).isTrue();
        assertThat(settlement.audioStoragePath()).isEqualTo("voice-report-drafts/a.m4a");
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<MapSqlParameterSource> parameters = ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbcTemplate).query(sql.capture(), parameters.capture(), any(RowMapper.class));
        assertThat(sql.getValue())
                .contains("set status = 'READY'", "cast(:result as jsonb)", "status = 'PROCESSING'",
                        "attempt = :attempt", "lease_expires_at > now()", "expires_at > now()");
        assertThat(parameters.getValue().getValue("attempt")).isEqualTo(2);
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectedResultTellsMissingJobFromOneThatMovedOn() {
        when(jdbcTemplate.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of());
        when(jdbcTemplate.queryForObject(anyString(), any(MapSqlParameterSource.class), eq(Integer.class)))
                .thenReturn(1, 0);

        assertThat(repository.complete(JOB_ID, 1, "{}").outcome())
                .isEqualTo(VoiceAnalysisJobRepository.Outcome.NOT_OWNED);
        assertThat(repository.fail(JOB_ID, 1, "no_speech", false, 3).outcome())
                .isEqualTo(VoiceAnalysisJobRepository.Outcome.NOT_FOUND);
    }

    @Test
    @SuppressWarnings("unchecked")
    void failureRequeuesOnlyWhenRetryableAndAttemptsRemain() {
        when(jdbcTemplate.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of(new VoiceAnalysisJobRepository.Settlement(
                        VoiceAnalysisJobRepository.Outcome.ACCEPTED, false, null)));

        repository.fail(JOB_ID, 1, "audio_download_failed", true, 3);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<MapSqlParameterSource> parameters = ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbcTemplate).query(sql.capture(), parameters.capture(), any(RowMapper.class));
        assertThat(sql.getValue())
                .contains("when :retryable and attempt < :maxAttempts then 'QUEUED' else 'FAILED'",
                        "status = 'PROCESSING'", "attempt = :attempt", "lease_expires_at > now()");
        assertThat(parameters.getValue().getValue("retryable")).isEqualTo(true);
        assertThat(parameters.getValue().getValue("errorCode")).isEqualTo("audio_download_failed");
    }
}
