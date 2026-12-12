package com.bodeul.core.voice;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import static org.assertj.core.api.Assertions.assertThat;

class VoiceReportDraftMigrationContractTests {

    @Test
    void draftsArePrivateShortLivedAndOnlyTheCoreRuntimeTouchesThem() throws Exception {
        String sql = new ClassPathResource("db/migration/V28__add_voice_report_drafts.sql")
                .getContentAsString(StandardCharsets.UTF_8);

        assertThat(sql).contains(
                "unique (companion_session_id, client_request_id)",
                "'UPLOADING', 'QUEUED', 'PROCESSING', 'READY', 'FAILED', 'CONFIRMED', 'DISCARDED'",
                "octet_length(result::text) <= 2097152",
                "interval '24 hours'",
                "revoke all on table bodeul.voice_report_drafts",
                "grant select, insert, update on table bodeul.voice_report_drafts to bodeul_core_runtime",
                "enable row level security")
                .doesNotContain(
                        "grant delete", "to anon", "to authenticated", "to service_role",
                        "to bodeul_admin_runtime", "to bodeul_retention_runtime",
                        "alter table bodeul.session_reports");
    }

    @Test
    void processingRowsAlwaysCarryALeaseAndResultsOnlyLiveWhileReady() throws Exception {
        String sql = new ClassPathResource("db/migration/V28__add_voice_report_drafts.sql")
                .getContentAsString(StandardCharsets.UTF_8);

        assertThat(sql).contains(
                "status <> 'PROCESSING'",
                "lease_expires_at > claimed_at",
                "status in ('READY', 'CONFIRMED') and purged_at is null",
                "where status = 'QUEUED'");
    }

    @Test
    void rollbackRefusesToDropUnpurgedDrafts() throws Exception {
        String sql = Files.readString(Path.of("db/rollback/V28__remove_voice_report_drafts.sql"));

        assertThat(sql).containsSubsequence(
                        "begin;", "in access exclusive mode", "if exists",
                        "drop table bodeul.voice_report_drafts", "commit;")
                .doesNotContain("delete from", "truncate", "cascade", "flyway_schema_history");
    }
}
