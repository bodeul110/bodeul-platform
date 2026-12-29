package com.bodeul.core.auth;

import java.util.Base64;
import java.util.Map;
import java.util.UUID;

import com.bodeul.core.config.SecurityConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.firebase.auth.FirebaseAuth;
import org.springframework.jdbc.core.JdbcTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = EmailRecoveryController.class,
        properties = {"bodeul.app-check.mode=observe", "bodeul.email-recovery.enabled=true"})
@ActiveProfiles({"database", "preview"})
@Import({SecurityConfig.class, ApiErrorWriter.class})
class EmailRecoveryApiTests {
    private static final String PATH = "/api/auth/password-recovery/";
    private static final String PROOF = "X-Firebase-AppCheck";
    private static final String KEY = Base64.getEncoder().encodeToString(
            EmailRecoveryServiceTests.deviceKeys().getPublic().getEncoded());
    private static final String REQUEST = "{\"email\":\"Sample@example.org\",\"device\":\"" + KEY + "\"}";
    @Autowired MockMvc mvc;
    @MockitoBean FirebaseTokenVerifier auth;
    @MockitoBean AppCheckTokenVerifier appCheck;
    @MockitoBean EmailRecoveryService recovery;

    @BeforeEach
    void proof() {
        when(appCheck.verify("app")).thenReturn(new AppCheckTokenVerifier.VerifiedToken("1:533563500316:android:test"));
        when(appCheck.verify("web")).thenReturn(new AppCheckTokenVerifier.VerifiedToken("1:533563500316:web:test"));
        when(appCheck.verify("bad")).thenThrow(new AppCheckTokenVerifier.InvalidTokenException());
    }

    @Test
    void missingInvalidDuplicateAndNonAndroidProofDoNotReachTheService() throws Exception {
        for (String path : new String[]{PATH + "request", PATH + "verify"}) {
            mvc.perform(post(path)).andExpect(status().isUnauthorized());
            mvc.perform(post(path).header(PROOF, "bad")).andExpect(status().isUnauthorized());
            mvc.perform(post(path).header(PROOF, "web")).andExpect(status().isUnauthorized());
            mvc.perform(post(path).header(PROOF, "app", "app")).andExpect(status().isUnauthorized());
        }
        mvc.perform(post("/api/auth/me").header(PROOF, "app")).andExpect(status().isUnauthorized());
        verifyNoInteractions(recovery);
    }

    @Test
    void requestAndVerificationNeedOnlyAppProofAndResponsesAreNotCached() throws Exception {
        UUID id = UUID.randomUUID();
        when(recovery.request(eq("sample@example.org"), any(RecoveryDevice.class))).thenReturn(Map.of("session", id.toString()), Map.of("error", "limited"));
        when(recovery.verify(eq("sample@example.org"), eq(id), eq("012345"), any(RecoveryDevice.class)))
                .thenReturn(Map.of("sealedAction", "opaque"));
        mvc.perform(post(PATH + "request").header(PROOF, "app").contentType("application/json").content(REQUEST))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.session").value(id.toString())).andExpect(jsonPath("$.action").doesNotExist());
        mvc.perform(post(PATH + "request").header(PROOF, "app").contentType("application/json").content(REQUEST))
                .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.error").value("limited"));
        mvc.perform(post(PATH + "verify").header(PROOF, "app").contentType("application/json")
                .content("""
                        {"email":"sample@example.org","session":"%s","code":"012345","device":"%s"}
                        """.formatted(id, KEY)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.sealedAction").value("opaque")).andExpect(jsonPath("$.action").doesNotExist());
        verifyNoInteractions(auth);
    }

    @Test
    void invalidInputCannotChangeSenderOrSendAPassword() throws Exception {
        for (String body : new String[]{"{}", "{", REQUEST.replace(KEY, "invalid"), "{\"email\":\"a@example.org,b@example.org\"}",
                "{\"email\":\"a@example.org\",\"password\":\"not-accepted\"}"}) {
            mvc.perform(post(PATH + "request").header(PROOF, "app").contentType("application/json").content(body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("invalid"));
        }
        mvc.perform(post(PATH + "verify").header(PROOF, "app").contentType("application/json")
                .content("""
                        {"email":"sample@example.org","session":"%s","code":"12345","device":"%s"}
                        """.formatted(UUID.randomUUID(), KEY))).andExpect(status().isBadRequest());
        verifyNoInteractions(recovery);
    }

    @Test
    void activationRequiresBothKeysAndThePreviewFirebaseProject() {
        var runner = new WebApplicationContextRunner()
                .withUserConfiguration(EmailRecoveryConfiguration.class, EmailRecoveryController.class)
                .withBean(AppUserRepository.class, () -> mock(AppUserRepository.class))
                .withBean(ObjectMapper.class, () -> new ObjectMapper())
                .withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
                .withPropertyValues("spring.profiles.active=preview,database", "bodeul.email-recovery.enabled=true",
                        "FIREBASE_PROJECT_ID=bodeul-dev", "bodeul.app-check.project-number=533563500316");
        try (var admin = mockStatic(FirebaseAdminConfiguration.class); var firebase = mockStatic(FirebaseAuth.class)) {
            runner.run(ctx -> assertThat(ctx).hasFailed());
            var configured = runner.withPropertyValues("BODEUL_RESEND_API_KEY=re_" + UUID.randomUUID(),
                    "BODEUL_RECOVERY_HMAC_KEY=" + Base64.getEncoder().encodeToString(new byte[32]));
            configured.withPropertyValues("FIREBASE_PROJECT_ID=wrong").run(ctx -> assertThat(ctx).hasFailed());
            configured.withPropertyValues("bodeul.app-check.project-number=0").run(ctx -> assertThat(ctx).hasFailed());
            configured.run(ctx -> {
                assertThat(ctx).hasNotFailed();
                assertThat(ctx).hasSingleBean(EmailRecoveryController.class);
                assertThat(ctx).hasSingleBean(EmailRecoveryService.class);
            });
        }
    }

    @Test
    void disabledByDefaultAndNeverAvailableOnProduction() {
        for (String profiles : new String[]{"production", "production,preview", "local", "preview"}) {
            new WebApplicationContextRunner()
                    .withUserConfiguration(EmailRecoveryConfiguration.class, EmailRecoveryController.class)
                    .withPropertyValues("spring.profiles.active=" + profiles,
                            "bodeul.email-recovery.enabled=" + !profiles.equals("preview"))
                    .run(ctx -> {
                        assertThat(ctx).hasNotFailed();
                        assertThat(ctx).doesNotHaveBean(EmailRecoveryController.class);
                        assertThat(ctx).doesNotHaveBean(EmailRecoveryService.class);
                    });
        }
    }
}
