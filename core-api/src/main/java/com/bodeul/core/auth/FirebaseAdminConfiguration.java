package com.bodeul.core.auth;

import java.time.Instant;
import java.util.Objects;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.cloud.FirestoreClient;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.AuthErrorCode;
import com.google.firebase.auth.FirebaseAuthException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class FirebaseAdminConfiguration {

    private static final String APP_NAME = "bodeul-core-api";
    private static final Logger LOGGER = LoggerFactory.getLogger(FirebaseAdminConfiguration.class);

    @Bean
    @ConditionalOnMissingBean(FirebaseTokenVerifier.class)
    FirebaseTokenVerifier firebaseTokenVerifier(
            @Value("${FIREBASE_PROJECT_ID:}") String projectId) {
        return createVerifier(projectId, this::createDecoder);
    }

    @Bean
    @ConditionalOnMissingBean(FirebaseAccountStatus.class)
    FirebaseAccountStatus firebaseAccountStatus(@Value("${FIREBASE_PROJECT_ID:}") String projectId) {
        if (projectId == null || projectId.isBlank()) {
            return uid -> { throw new FirebaseAccountStatus.UnavailableException(); };
        }
        final FirebaseAuth auth;
        try {
            auth = FirebaseAuth.getInstance(getOrInitializeApp(projectId.trim()));
        } catch (Exception exception) {
            return uid -> { throw new FirebaseAccountStatus.UnavailableException(); };
        }
        return accountStatus(auth);
    }

    @Bean
    @ConditionalOnMissingBean(ManagerDocumentApproval.class)
    ManagerDocumentApproval managerDocumentApproval(@Value("${FIREBASE_PROJECT_ID:}") String projectId) {
        return new ManagerDocumentApproval(() -> {
            if (projectId == null || projectId.isBlank()) throw new FirebaseAccountStatus.UnavailableException();
            try {
                return FirestoreClient.getFirestore(getOrInitializeApp(projectId.trim()));
            } catch (Exception unavailable) {
                throw new FirebaseAccountStatus.UnavailableException();
            }
        });
    }

    static FirebaseAccountStatus accountStatus(FirebaseAuth auth) {
        return new FirebaseAccountStatus() {
            @Override
            public boolean isActive(String uid) {
                return lookup(uid).active();
            }

            @Override
            public Account lookup(String uid) {
                if (uid == null || uid.isBlank() || uid.length() > 128) return new Account(false, null);
                try {
                    var user = auth.getUser(uid);
                    if (user.isDisabled()) return new Account(false, null);
                    // 기존 활성 확인 응답에서 읽는다. DB에 계정을 연결한 날은 가입일이 아니다.
                    var metadata = user.getUserMetadata();
                    long created = metadata == null ? 0 : metadata.getCreationTimestamp();
                    return new Account(true, created > 0 ? Instant.ofEpochMilli(created) : null);
                } catch (FirebaseAuthException exception) {
                    if (exception.getAuthErrorCode() == AuthErrorCode.USER_NOT_FOUND) {
                        return new Account(false, null);
                    }
                    throw new FirebaseAccountStatus.UnavailableException();
                }
            }
        };
    }

    static FirebaseTokenVerifier createVerifier(String projectId, DecoderFactory decoderFactory) {
        if (projectId == null || projectId.isBlank()) {
            return unavailableVerifier();
        }

        final TokenDecoder decoder;
        try {
            decoder = decoderFactory.create(projectId.trim());
        } catch (Exception exception) {
            LOGGER.error("Firebase Admin SDK 초기화에 실패했습니다. project ID와 ADC 설정을 확인하세요.");
            return unavailableVerifier();
        }

        return idToken -> {
            try {
                return new FirebaseTokenVerifier.VerifiedToken(decoder.verifyAndGetUid(idToken));
            } catch (FirebaseTokenVerifier.InvalidTokenException exception) {
                throw exception;
            } catch (Exception exception) {
                throw new FirebaseTokenVerifier.InvalidTokenException();
            }
        };
    }

    private static FirebaseTokenVerifier unavailableVerifier() {
        return idToken -> {
            throw new FirebaseTokenVerifier.UnavailableException();
        };
    }

    private TokenDecoder createDecoder(String projectId) throws Exception {
        FirebaseApp app = getOrInitializeApp(projectId);
        FirebaseAuth auth = FirebaseAuth.getInstance(app);
        return idToken -> auth.verifyIdToken(idToken).getUid();
    }

    static synchronized FirebaseApp getOrInitializeApp(String projectId) throws Exception {
        FirebaseApp app = FirebaseApp.getApps().stream()
                .filter(candidate -> APP_NAME.equals(candidate.getName()))
                .findFirst().orElse(null);
        if (app == null) {
            FirebaseOptions options = FirebaseOptions.builder()
                    .setCredentials(GoogleCredentials.getApplicationDefault())
                    .setProjectId(projectId)
                    .build();
            app = FirebaseApp.initializeApp(options, APP_NAME);
        }

        String configuredProjectId = app.getOptions().getProjectId();
        if (!Objects.equals(projectId, configuredProjectId)) {
            throw new IllegalStateException("Firebase project 설정이 일치하지 않습니다.");
        }
        return app;
    }

    @FunctionalInterface
    interface DecoderFactory {
        TokenDecoder create(String projectId) throws Exception;
    }

    @FunctionalInterface
    interface TokenDecoder {
        String verifyAndGetUid(String idToken) throws Exception;
    }
}
