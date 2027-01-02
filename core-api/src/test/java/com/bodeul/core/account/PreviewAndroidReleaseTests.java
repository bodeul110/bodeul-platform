package com.bodeul.core.account;

import java.util.Optional;
import java.util.UUID;

import com.bodeul.core.auth.*;
import com.bodeul.core.config.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = PreviewAndroidReleaseController.class,
        properties = {"bodeul.app-check.mode=off", "FIREBASE_PROJECT_ID=bodeul-dev"})
@ActiveProfiles({"database","preview"})
@Import({SecurityConfig.class, ApiErrorWriter.class})
class PreviewAndroidReleaseTests {
    private static final String PATH = "/api/account/preview-android-release";
    private static final String PROOF = "X-Firebase-AppCheck";
    private final UUID id = UUID.randomUUID();
    @Autowired MockMvc mvc;
    @MockitoBean FirebaseTokenVerifier auth;
    @MockitoBean AppUserRepository members;
    @MockitoBean AppCheckTokenVerifier appCheck;

    @BeforeEach
    void prepare() {
        when(auth.verify("session")).thenReturn(new FirebaseTokenVerifier.VerifiedToken("self"));
        when(members.findByFirebaseUid("self")).thenReturn(Optional.of(
                new AppUserRepository.AppUser(id, "self", AppUserRole.PATIENT)));
        when(appCheck.verify("app")).thenReturn(new AppCheckTokenVerifier.VerifiedToken("1:533563500316:android:test"));
    }

    @Test
    void requiresMemberAndAppCheckEvenInObservationMode() throws Exception {
        mvc.perform(get(PATH).header("Authorization", "Bearer session")).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).header(PROOF, "app")).andExpect(status().isUnauthorized());
        when(members.findByFirebaseUid("self")).thenReturn(Optional.of(
                new AppUserRepository.AppUser(id, "self", AppUserRole.ADMIN)));
        mvc.perform(get(PATH).header(PROOF, "app").header("Authorization", "Bearer session"))
                .andExpect(status().isForbidden());
    }

    @Test
    void currentBuildOnlyGivesVersionAndTrustedChannel() throws Exception {
        mvc.perform(get(PATH).header(PROOF, "app").header("Authorization", "Bearer session"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.versionCode").value(1)).andExpect(jsonPath("$.channel").value("TEAM"))
                .andExpect(jsonPath("$.url").doesNotExist());
    }

    @Test
    void configurationCannotOverrideTheDownloadAddress() {
        var manager = new AppUserRepository.AppUser(id, "manager", AppUserRole.MANAGER);
        for (String version : java.util.List.of("-1", "0", "01", "2100000001", "1.2.3", "10000000000")) {
            org.junit.jupiter.api.Assertions.assertEquals(503,
                    new PreviewAndroidReleaseController(version, "PLAY").current(manager).getStatusCode().value());
        }
        org.junit.jupiter.api.Assertions.assertEquals(503, new PreviewAndroidReleaseController(
                "2", "https://unknown.invalid/").current(manager).getStatusCode().value());
        org.junit.jupiter.api.Assertions.assertEquals(2,
                new PreviewAndroidReleaseController("2", "FIREBASE").current(manager).getBody().versionCode());
    }
}
