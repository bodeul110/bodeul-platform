package com.bodeul.core.auth;

import java.util.Base64;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.firebase.auth.FirebaseAuth;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration(proxyBeanMethods = false)
@Profile("preview & !production")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(name = "bodeul.email-recovery.enabled", havingValue = "true")
class EmailRecoveryConfiguration {
    @Bean(destroyMethod = "close", defaultCandidate = false)
    ExecutorService recoveryDeliveries() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    @Bean
    EmailRecoveryService emailRecoveryService(JdbcTemplate jdbc, AppUserRepository users, ObjectMapper json,
            @Qualifier("recoveryDeliveries") ExecutorService deliveries,
            @Value("${FIREBASE_PROJECT_ID:}") String project,
            @Value("${bodeul.app-check.project-number:}") String number,
            @Value("${BODEUL_RESEND_API_KEY:}") String apiKey,
            @Value("${BODEUL_RECOVERY_HMAC_KEY:}") String hmacKey) throws Exception {
        if (!"bodeul-dev".equals(project) || !"533563500316".equals(number)) {
            throw new IllegalStateException("개발 Firebase에서만 이메일 인증번호를 사용할 수 있습니다.");
        }
        var sender = new ResendRecoveryMail(apiKey, json);
        FirebaseAuth auth = FirebaseAuth.getInstance(FirebaseAdminConfiguration.getOrInitializeApp(project));
        return new EmailRecoveryService(new EmailRecoveryRepository(jdbc), new FirebaseRecoveryAccount(auth, users),
                sender, Base64.getDecoder().decode(hmacKey), deliveries);
    }
}
