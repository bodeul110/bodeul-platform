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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = PreviewMemberChoicesController.class,
        properties = {"bodeul.app-check.mode=off", "FIREBASE_PROJECT_ID=bodeul-dev"})
@ActiveProfiles({"database","preview"})
@Import({SecurityConfig.class, ApiErrorWriter.class})
class PreviewMemberChoicesTests {
    private static final String PATH = "/api/account/preview-choices";
    private static final String PROOF = "X-Firebase-AppCheck";
    private final UUID id = UUID.randomUUID();
    @Autowired MockMvc mvc;
    @MockitoBean FirebaseTokenVerifier auth;
    @MockitoBean AppUserRepository members;
    @MockitoBean AppCheckTokenVerifier appCheck;
    @MockitoBean JdbcTemplate jdbc;

    @BeforeEach
    void prepare() {
        when(auth.verify("session")).thenReturn(new FirebaseTokenVerifier.VerifiedToken("self"));
        when(members.findByFirebaseUid("self")).thenReturn(Optional.of(
                new AppUserRepository.AppUser(id, "self", AppUserRole.PATIENT)));
        when(appCheck.verify("app")).thenReturn(new AppCheckTokenVerifier.VerifiedToken("1:533563500316:android:test"));
    }

    @Test
    void selfOnlyEvenWithAppCheckObservationOff() throws Exception {
        mvc.perform(get(PATH).header("Authorization","Bearer session")).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).header(PROOF,"app")).andExpect(status().isUnauthorized());
        when(members.findByFirebaseUid("self")).thenReturn(Optional.of(
                new AppUserRepository.AppUser(id, "self", AppUserRole.ADMIN)));
        mvc.perform(get(PATH).header(PROOF,"app").header("Authorization","Bearer session"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(jdbc);
    }

    @Test
    void startsWithUncheckedOptionsAndDoesNotCache() throws Exception {
        mvc.perform(get(PATH).header(PROOF,"app").header("Authorization","Bearer session"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.revision").value(0)).andExpect(jsonPath("$.collection").value(false))
                .andExpect(jsonPath("$.promotions").value(false)).andExpect(jsonPath("$.withdrawalRequested").value(false))
                .andExpect(jsonPath("$.userId").doesNotExist());
    }

    @Test
    void rejectsClientIdentityAndStaleRevision() throws Exception {
        for (String json : new String[]{
                "{\"revision\":0,\"field\":\"promotions\",\"enabled\":true,\"uid\":\"other\"}",
                "{\"revision\":0,\"field\":\"role\",\"enabled\":true}",
                "{\"revision\":0.1,\"field\":\"collection\",\"enabled\":true}",
                "{\"revision\":0,\"field\":\"withdrawal\",\"enabled\":\"true\"}"}) {
            mvc.perform(put(PATH).header(PROOF,"app").header("Authorization","Bearer session")
                    .contentType("application/json").content(json)).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(jdbc);
        mvc.perform(put(PATH).header(PROOF,"app").header("Authorization","Bearer session")
                .contentType("application/json").content("{\"revision\":3,\"field\":\"collection\",\"enabled\":false}"))
                .andExpect(status().isConflict());
        verify(jdbc).queryForObject(anyString(), eq(Boolean.class), eq(id), eq(3L), eq("collection"), eq(false));
    }
}
