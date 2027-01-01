package com.bodeul.core.consent;

import java.util.Set;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRepository.AppUser;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/** 패키지 비공개 저장소를 실제 트랜잭션 프록시로 연결하는 격리 DB 테스트 구성. */
@TestConfiguration(proxyBeanMethods = false)
@EnableTransactionManagement(proxyTargetClass = true)
@Import({DefaultGuardianBookingApprovalService.class, JdbcGuardianBookingApprovalRepository.class,
        DefaultGuardianSharingConsentService.class, JdbcGuardianSharingConsentRepository.class,
        GuardianSharingConsentAuthorizer.class})
public class GuardianBookingPostgresConfiguration {
    public static void shareChat(ApplicationContext context, AppUser patient, UUID id) {
        context.getBean(GuardianSharingConsentService.class).grant(patient, id,
                Set.of(AdultPatientGuardianSharingPolicy.InformationScope.APPOINTMENT,
                        AdultPatientGuardianSharingPolicy.InformationScope.CHAT), true);
    }

    public static void shareAppointment(ApplicationContext context, AppUser patient, UUID id, boolean share) {
        var consents = context.getBean(GuardianSharingConsentService.class);
        if (share) {
            consents.grant(patient, id, Set.of(AdultPatientGuardianSharingPolicy.InformationScope.APPOINTMENT), true);
        } else {
            consents.revoke(patient, id);
        }
    }
}
