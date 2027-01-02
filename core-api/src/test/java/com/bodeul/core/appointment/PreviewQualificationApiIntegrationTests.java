package com.bodeul.core.appointment;

import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.bodeul.core.appointment.PreviewQualificationService.Item;
import com.bodeul.core.auth.ApiErrorWriter;
import com.bodeul.core.auth.AppCheckTokenVerifier;
import com.bodeul.core.auth.AppUserRepository;
import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.auth.FirebaseAccountStatus;
import com.bodeul.core.auth.FirebaseTokenVerifier;
import com.bodeul.core.config.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = PreviewQualificationController.class,
        properties = {"bodeul.app-check.mode=observe", "bodeul.manager-matching.enabled=true",
                "bodeul.match-payment-preview.enabled=true", "bodeul.care-details-preview.enabled=true"})
@Import({SecurityConfig.class, ApiErrorWriter.class, PreviewQualificationService.class})
@ActiveProfiles({"database", "preview"})
class PreviewQualificationApiIntegrationTests {
    private static final String PATH = "/api/appointments/manager-matches/qualifications";
    private static final AppUser MANAGER = new AppUser(UUID.randomUUID(), "test-manager", AppUserRole.MANAGER);
    private static final AppUser PATIENT = new AppUser(UUID.randomUUID(), "test-patient", AppUserRole.PATIENT);
    private static final AppUser GUARDIAN = new AppUser(UUID.randomUUID(), "test-guardian", AppUserRole.GUARDIAN);
    private static final Instant TIME = Instant.parse("2026-01-01T01:00:00Z");
    private static final byte[] PIXELS = new byte[32768];
    private static final String IMAGE = Base64.getEncoder().encodeToString(PIXELS);
    private static final String ADD = """
            {"kind":"CARE","version":0,"image":"%s"}
            """;
    private static final String REMOVE = """
            {"kind":"PRIVATE","version":3,"image":""}
            """;

    @Autowired MockMvc mvc;
    @MockitoBean FirebaseTokenVerifier auth;
    @MockitoBean AppCheckTokenVerifier check;
    @MockitoBean AppUserRepository users;
    @MockitoBean FirebaseAccountStatus accounts;
    @MockitoBean PreviewQualificationRepository repository;

    @BeforeEach
    void setup() {
        when(check.verify("app")).thenReturn(new AppCheckTokenVerifier.VerifiedToken("test-app"));
        for (AppUser user : List.of(MANAGER, PATIENT, GUARDIAN)) {
            when(auth.verify(user.firebaseUid())).thenReturn(new FirebaseTokenVerifier.VerifiedToken(user.firebaseUid()));
            when(users.findByFirebaseUid(user.firebaseUid())).thenReturn(Optional.of(user));
        }
        when(accounts.isActive(MANAGER.firebaseUid())).thenReturn(true);
    }

    @Test
    void appCheckAndActiveManagerRequiredForBothMethods() throws Exception {
        for (var req : List.of(get(PATH), post(PATH).contentType("application/json").content(REMOVE))) {
            mvc.perform(req.header("Authorization", "Bearer " + MANAGER.firebaseUid()))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").value("missing_app_check"));
        }
        mvc.perform(as(PATIENT, get(PATH))).andExpect(status().isForbidden());
        mvc.perform(as(GUARDIAN, post(PATH).content(REMOVE))).andExpect(status().isForbidden());
        verifyNoInteractions(accounts, repository);
        when(accounts.isActive(MANAGER.firebaseUid())).thenReturn(false)
                .thenThrow(new FirebaseAccountStatus.UnavailableException());
        mvc.perform(as(MANAGER, post(PATH).content(REMOVE))).andExpect(status().isForbidden());
        mvc.perform(as(MANAGER, get(PATH))).andExpect(status().isServiceUnavailable());
        verifyNoInteractions(repository);
    }

    @Test
    void ownListAndSubmissionOnlyExposeThePreviewContract() throws Exception {
        when(repository.read(MANAGER.id())).thenReturn(List.of()).thenReturn(List.of(
                new Item("PRIVATE", "REJECTED", 2, PIXELS, TIME),
                new Item("DEMENTIA", "APPROVED", 4, PIXELS, TIME)));
        mvc.perform(as(MANAGER, get(PATH))).andExpect(status().isOk())
                .andExpect(content().json("{\"items\":[]}", JsonCompareMode.STRICT));
        mvc.perform(as(MANAGER, get(PATH))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {"items":[{"kind":"PRIVATE","status":"REJECTED","version":2,"image":"%s","updatedAt":"%s"},
                                  {"kind":"DEMENTIA","status":"APPROVED","version":4,"image":"%s","updatedAt":"%s"}]}
                        """.formatted(IMAGE, TIME, IMAGE, TIME), JsonCompareMode.STRICT));
        when(repository.write(MANAGER.id(), "CARE", 0, PIXELS, false)).thenReturn(
                List.of(new Item("CARE", "PENDING", 1, PIXELS, TIME)));
        mvc.perform(as(MANAGER, post(PATH).content(ADD.formatted(IMAGE)))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {"items":[{"kind":"CARE","status":"PENDING","version":1,"image":"%s","updatedAt":"%s"}]}
                        """.formatted(IMAGE, TIME), JsonCompareMode.STRICT));
    }

    @Test
    void publicBadgeOptInOnlyAcceptsAnExplicitChoiceWithANewSubmission() throws Exception {
        String optIn = ",\"publishOnApproval\":true}";
        when(repository.write(MANAGER.id(), "CARE", 0, PIXELS, true)).thenReturn(
                List.of(new Item("CARE", "PENDING", 1, PIXELS, TIME)));
        mvc.perform(as(MANAGER, post(PATH).content(ADD.formatted(IMAGE).replace("}", optIn))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].status").value("PENDING"));
        mvc.perform(as(MANAGER, post(PATH).content(REMOVE.replace("}", optIn)))).andExpect(status().isBadRequest());
        mvc.perform(as(MANAGER, post(PATH).content(ADD.formatted(IMAGE).replace("}", ",\"publishOnApproval\":1}"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void removalKeepsVersionAndStaleChangesFailWithoutEchoingDetails() throws Exception {
        when(repository.write(MANAGER.id(), "PRIVATE", 3, new byte[0], false))
                .thenReturn(List.of(new Item("PRIVATE", "REMOVED", 4, new byte[0], TIME)))
                .thenThrow(AppointmentException.qualificationConflict());
        mvc.perform(as(MANAGER, post(PATH).content(REMOVE))).andExpect(status().isOk())
                .andExpect(content().json("""
                        {"items":[{"kind":"PRIVATE","status":"REMOVED","version":4,"image":"","updatedAt":"%s"}]}
                        """.formatted(TIME), JsonCompareMode.STRICT));
        mvc.perform(as(MANAGER, post(PATH).content(REMOVE))).andExpect(status().isConflict())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.error").value("qualification_version_conflict"));
        when(repository.read(MANAGER.id())).thenThrow(AppointmentException.qualificationUnavailable());
        mvc.perform(as(MANAGER, get(PATH))).andExpect(status().isServiceUnavailable());
    }

    @Test
    void cannotSubmitIdentityStatusMetadataOrNonCanonicalPixels() throws Exception {
        mvc.perform(as(MANAGER, get(PATH).param("managerId", "other"))).andExpect(status().isBadRequest());
        mvc.perform(as(MANAGER, post(PATH).param("kind", "CARE").content(REMOVE))).andExpect(status().isBadRequest());
        for (String payload : List.of("{}", REMOVE.replace("PRIVATE", "OTHER"),
                REMOVE.replace("3", "-1"), REMOVE.replace("3", "0.5"), REMOVE.replace("3", "\"3\""),
                REMOVE.replace("3", "9223372036854775808"), REMOVE.replace("3", "0"),
                REMOVE.replace("}", ",\"status\":\"APPROVED\"}"),
                REMOVE.replace("}", ",\"managerId\":\"other\"}"),
                REMOVE.replace("}", ",\"filename\":\"example\"}"),
                ADD.formatted("https://example.invalid"), ADD.formatted("AA=="),
                ADD.formatted(IMAGE.substring(0, IMAGE.length() - 1)),
                ADD.formatted(IMAGE.substring(0, IMAGE.length() - 2) + "B="),
                ADD.formatted("A".repeat(IMAGE.length())), ADD.formatted("!".repeat(IMAGE.length())))) {
            mvc.perform(as(MANAGER, post(PATH).content(payload))).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(repository, accounts);
    }

    @Test
    void noRouteOrRepositoryInProductionOrWithoutPreviewFlags() {
        var runner = new ApplicationContextRunner().withUserConfiguration(PreviewQualificationController.class,
                PreviewQualificationService.class, PreviewQualificationRepository.class);
        for (String profiles : List.of("production,database", "preview,production,database", "database", "preview", "preview,database")) {
            for (String disabled : List.of("none", PreviewPaymentService.PROPERTY, PreviewCareDetailsService.PROPERTY,
                    "bodeul.manager-matching.enabled")) {
                if ("preview,database".equals(profiles) && "none".equals(disabled)) continue;
                runner.withPropertyValues("spring.profiles.active=" + profiles,
                        PreviewPaymentService.PROPERTY + "=" + !disabled.equals(PreviewPaymentService.PROPERTY),
                        PreviewCareDetailsService.PROPERTY + "=" + !disabled.equals(PreviewCareDetailsService.PROPERTY),
                        "bodeul.manager-matching.enabled=" + !disabled.equals("bodeul.manager-matching.enabled"))
                        .run(context -> {
                            assertThat(context).hasNotFailed();
                            assertThat(context).doesNotHaveBean(PreviewQualificationController.class);
                            assertThat(context).doesNotHaveBean(PreviewQualificationService.class);
                            assertThat(context).doesNotHaveBean(PreviewQualificationRepository.class);
                        });
            }
        }
    }

    private static MockHttpServletRequestBuilder as(AppUser user, MockHttpServletRequestBuilder req) {
        return req.header("Authorization", "Bearer " + user.firebaseUid())
                .header("X-Firebase-AppCheck", "app").contentType("application/json");
    }
}
