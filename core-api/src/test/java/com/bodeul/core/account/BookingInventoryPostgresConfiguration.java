package com.bodeul.core.account;

import java.util.Map;
import java.util.UUID;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import static org.assertj.core.api.Assertions.assertThat;

@TestConfiguration(proxyBeanMethods = false)
@Import({JdbcAccountDeletionImpactRepository.class, DefaultAccountDeletionReadinessService.class})
public class BookingInventoryPostgresConfiguration {
    public static Map<String, Long> completeCounts(ApplicationContext context, UUID userId, String firebaseUid) {
        return counts(context, userId, firebaseUid, AccountDeletionReadinessService.SourceStatus.COMPLETE);
    }

    public static Map<String, Long> partialCounts(ApplicationContext context, UUID userId, String firebaseUid) {
        return counts(context, userId, firebaseUid, AccountDeletionReadinessService.SourceStatus.PARTIAL);
    }

    private static Map<String, Long> counts(ApplicationContext context, UUID userId, String firebaseUid,
                                            AccountDeletionReadinessService.SourceStatus expected) {
        var result = context.getBean(AccountDeletionReadinessService.class).inspect(userId, firebaseUid);
        assertThat(result.deletionExecuted()).isFalse();
        assertThat(result.complete()).isFalse();
        var source = result.sources().getFirst();
        assertThat(source.status()).isEqualTo(expected);
        return source.counts();
    }
}
