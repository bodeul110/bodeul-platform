package com.bodeul.core.auth;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfEnvironmentVariable(named = "RECOVERY_TEST_DB_URL",
        matches = "^jdbc:postgresql://127[.]0[.]0[.]1:[0-9]{1,5}/bodeul_recovery_test$")
class EmailRecoveryPostgresTests {
    private JdbcTemplate owner;
    private EmailRecoveryRepository repository;
    private final UUID id = UUID.randomUUID();
    private final byte[] address = tag(1);
    private final byte[] code = tag(2);
    private final byte[] uid = tag(3);

    private static byte[] tag(int value) {
        byte[] result = new byte[32];
        result[0] = (byte) value;
        return result;
    }

    private JdbcTemplate database(String role) {
        var source = new DriverManagerDataSource(System.getenv("RECOVERY_TEST_DB_URL"),
                "postgres", System.getenv("RECOVERY_TEST_DB_PASSWORD"));
        var properties = new Properties();
        properties.setProperty("options", "-c statement_timeout=5000 -c role=" + role);
        source.setConnectionProperties(properties);
        return new JdbcTemplate(source);
    }

    @BeforeEach
    void setUp() {
        owner = database("bodeul_migration");
        assertThat(owner.queryForObject("select current_database()", String.class)).isEqualTo("bodeul_recovery_test");
        assertThat(owner.queryForObject("select count(*) from bodeul.email_recovery_requests", Integer.class)).isZero();
        repository = new EmailRecoveryRepository(database("bodeul_core_runtime"));
        assertThat(repository.reserve(id, address)).isTrue();
    }

    @AfterEach
    void clean() {
        if (repository != null) owner.execute("delete from bodeul.email_recovery_requests");
    }

    @Test
    void twoConcurrentVerificationsOnlyProduceOneGrant() throws Exception {
        repository.activate(id, code, uid);
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<String> check = () -> {
                start.await(2, TimeUnit.SECONDS);
                return repository.consume(id, address, code);
            };
            var first = pool.submit(check);
            var second = pool.submit(check);
            start.countDown();
            assertThat(java.util.List.of(first.get(8, TimeUnit.SECONDS), second.get(8, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(HexFormat.of().formatHex(uid), "expired");
        }
        assertThat(repository.consume(id, address, code)).isEqualTo("expired");
    }

    @Test
    void resendClosesEarlierRequestEvenIfDeliveryFinishesLate() {
        assertThat(repository.reserve(UUID.randomUUID(), address)).isFalse();
        owner.update("update bodeul.email_recovery_requests set created_at = now() - interval '31 seconds'");
        UUID newer = UUID.randomUUID();
        assertThat(repository.reserve(newer, address)).isTrue();
        repository.activate(id, code, uid);
        assertThat(repository.consume(id, address, code)).isEqualTo("expired");
        repository.activate(newer, code, uid);
        assertThat(repository.consume(newer, tag(4), code)).isEqualTo("expired");
        owner.update("update bodeul.email_recovery_requests set created_at = now() - interval '3 minutes'");
        assertThat(repository.consume(newer, address, code)).isEqualTo("expired");
    }

    @Test
    void wrongCodeStopsAfterFiveAndNoDeliveryNeverVerifies() {
        assertThat(repository.consume(id, address, code)).isEqualTo("wrong");
        repository.activate(id, code, uid);
        for (int i = 0; i < 3; i++) assertThat(repository.consume(id, address, uid)).isEqualTo("wrong");
        assertThat(repository.consume(id, address, uid)).isEqualTo("expired");
        assertThat(repository.consume(id, address, code)).isEqualTo("expired");
    }

    @Test
    void limitsByMailboxAndGloballyAndDiscardsOldTags() {
        for (int i = 0; i < 4; i++) {
            owner.update("update bodeul.email_recovery_requests set created_at = created_at - interval '31 seconds'");
            assertThat(repository.reserve(UUID.randomUUID(), address)).isTrue();
        }
        owner.update("update bodeul.email_recovery_requests set created_at = created_at - interval '31 seconds'");
        assertThat(repository.reserve(UUID.randomUUID(), address)).isFalse();
        owner.update("""
                insert into bodeul.email_recovery_requests(request_id, address_tag)
                select gen_random_uuid(), ? from generate_series(1, 85)
                """, tag(99));
        assertThat(repository.reserve(UUID.randomUUID(), tag(100))).isFalse();
        owner.update("update bodeul.email_recovery_requests set created_at = now() - interval '24 hours'");
        assertThat(repository.reserve(UUID.randomUUID(), address)).isTrue();
        assertThat(owner.queryForObject("select count(*) from bodeul.email_recovery_requests", Integer.class)).isOne();
    }

    @Test
    void noDirectAccessAndRollbackPreservesRecentRequests() throws Exception {
        for (String role : new String[]{"bodeul_core_runtime", "bodeul_admin_runtime",
                "bodeul_retention_runtime", "authenticated", "anon", "service_role"}) {
            var db = database(role);
            assertThatThrownBy(() -> db.execute("select * from bodeul.email_recovery_requests"))
                    .isInstanceOf(DataAccessException.class);
            assertThatThrownBy(() -> db.execute("update bodeul.email_recovery_requests set attempts = 0"))
                    .isInstanceOf(DataAccessException.class);
            if (!role.equals("bodeul_core_runtime")) {
                assertThatThrownBy(() -> new EmailRecoveryRepository(db).reserve(UUID.randomUUID(), tag(8)))
                        .isInstanceOf(DataAccessException.class);
            }
        }
        String rollback = Files.readString(Path.of("db/rollback/V34__remove_email_password_recovery.sql"));
        assertThatThrownBy(() -> owner.execute(rollback)).isInstanceOf(DataAccessException.class);
        owner.update("update bodeul.email_recovery_requests set created_at = now() - interval '25 hours'");
        String migration = Files.readString(Path.of("src/main/resources/db/migration/V34__email_password_recovery.sql"));
        owner.execute(rollback);
        owner.execute(migration);
    }
}
