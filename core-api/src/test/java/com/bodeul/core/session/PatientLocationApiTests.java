package com.bodeul.core.session;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.bodeul.core.auth.ApiErrorWriter;
import com.bodeul.core.auth.AppCheckTokenVerifier;
import com.bodeul.core.auth.AppUserRepository;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.auth.FirebaseTokenVerifier;
import com.bodeul.core.config.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = PatientLocationController.class, properties = {
        "bodeul.app-check.mode=observe", "bodeul.patient-location-preview.enabled=true"})
@ActiveProfiles({"preview", "database"})
@Import({SecurityConfig.class, ApiErrorWriter.class})
class PatientLocationApiTests {
    private static final UUID SESSION = UUID.randomUUID();
    private static final String PATH = "/api/companion-sessions/" + SESSION + "/patient-location";
    private static final String PROOF = "X-Firebase-AppCheck";
    private final AppUserRepository.AppUser patient = new AppUserRepository.AppUser(
            UUID.randomUUID(), "patient", AppUserRole.PATIENT);
    @Autowired MockMvc mvc;
    @MockitoBean FirebaseTokenVerifier auth;
    @MockitoBean AppCheckTokenVerifier appCheck;
    @MockitoBean AppUserRepository users;
    @MockitoBean PatientLocationService service;

    @BeforeEach
    void setUp() {
        when(auth.verify("user")).thenReturn(new FirebaseTokenVerifier.VerifiedToken(patient.firebaseUid()));
        when(users.findByFirebaseUid(patient.firebaseUid())).thenReturn(Optional.of(patient));
        when(appCheck.verify("app")).thenReturn(new AppCheckTokenVerifier.VerifiedToken("test-app"));
    }

    @Test
    void requiresBothUserAndAppProofEvenInObserveMode() throws Exception {
        for (var request : new org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder[]{
                post(PATH), post(PATH + "/consent"), get(PATH), delete(PATH)}) {
            mvc.perform(request.header("Authorization", "Bearer user"))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").value("missing_app_check"));
        }
        mvc.perform(get(PATH).header(PROOF, "app")).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void sessionAndActorComeFromPathAndAuthenticationAndResponseIsNotCached() throws Exception {
        var id = UUID.randomUUID();
        var expires = Instant.parse("2026-12-31T01:02:03Z");
        var sharing = new PatientLocationService.State(true, id, null, null, null, expires);
        when(service.start(patient, SESSION, true)).thenReturn(sharing);
        mvc.perform(post(PATH + "/consent").header("Authorization", "Bearer user").header(PROOF, "app")
                .contentType("application/json").content("{\"consent\":true}"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.shareId").value(id.toString()))
                .andExpect(jsonPath("$.expiresAt").value(expires.toString()));
        var captured = expires.minusSeconds(120);
        when(service.record(patient, SESSION, id, 1.0, 2.0, captured))
                .thenReturn(new PatientLocationService.State(true, id, 1.0, 2.0, captured, expires));
        mvc.perform(post(PATH).header("Authorization", "Bearer user").header(PROOF, "app")
                .contentType("application/json").content("""
                {"shareId":"%s","latitude":1.0,"longitude":2.0,"capturedAt":"%s"}
                """.formatted(id, captured)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.latitude").value(1.0)).andExpect(jsonPath("$.longitude").value(2.0));
        when(service.read(patient, SESSION)).thenThrow(CompanionSessionException.permissionDenied());
        mvc.perform(get(PATH).header("Authorization", "Bearer user").header(PROOF, "app"))
                .andExpect(status().isForbidden()).andExpect(header().string("Cache-Control", "no-store"));
        when(service.stop(patient, SESSION)).thenReturn(new PatientLocationService.State(false, null, null, null, null, null));
        mvc.perform(delete(PATH).header("Authorization", "Bearer user").header(PROOF, "app"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sharing").value(false));
    }

    @Test
    void noConsentInvalidPointAndOtherRolesCannotSend() {
        var db = mock(JdbcTemplate.class);
        var locations = new PatientLocationService(db, "bodeul-dev", "533563500316", false);
        var guardian = new AppUserRepository.AppUser(UUID.randomUUID(), "guardian", AppUserRole.GUARDIAN);
        var manager = new AppUserRepository.AppUser(UUID.randomUUID(), "manager", AppUserRole.MANAGER);
        assertThatThrownBy(() -> locations.start(patient, SESSION, false)).isInstanceOf(CompanionSessionException.class);
        assertThatThrownBy(() -> locations.stop(guardian, SESSION)).isInstanceOf(CompanionSessionException.class);
        assertThatThrownBy(() -> locations.read(manager, SESSION)).isInstanceOf(CompanionSessionException.class);
        assertThatThrownBy(() -> locations.record(guardian, SESSION, UUID.randomUUID(), 0d, 0d, Instant.now()))
                .isInstanceOf(CompanionSessionException.class);
        assertThatThrownBy(() -> locations.record(patient, SESSION, UUID.randomUUID(), Double.NaN, 0d, Instant.now()))
                .isInstanceOf(CompanionSessionException.class);
        assertThatThrownBy(() -> locations.record(patient, SESSION, UUID.randomUUID(), 0d, 0d, Instant.now().minusSeconds(70)))
                .isInstanceOf(CompanionSessionException.class);
        verifyNoInteractions(db);
    }

    @Test
    void previewOnlyAndDefaultOff() {
        for (String profiles : new String[]{"preview,database", "database", "production,preview,database"}) {
            new WebApplicationContextRunner()
                    .withUserConfiguration(PatientLocationController.class, PatientLocationService.class)
                    .withPropertyValues("spring.profiles.active=" + profiles,
                            PatientLocationService.PROPERTY + "=" + !profiles.equals("preview,database"))
                    .run(context -> {
                        assertThat(context).doesNotHaveBean(PatientLocationController.class);
                        assertThat(context).doesNotHaveBean(PatientLocationService.class);
                    });
        }
        assertThatThrownBy(() -> new PatientLocationService(mock(JdbcTemplate.class), "other", "533563500316", false))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new PatientLocationService(mock(JdbcTemplate.class), "bodeul-dev", "533563500316", true))
                .isInstanceOf(IllegalStateException.class);
    }
}
