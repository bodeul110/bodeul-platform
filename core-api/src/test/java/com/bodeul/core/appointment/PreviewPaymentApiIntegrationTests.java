package com.bodeul.core.appointment;

import java.util.Optional;
import java.util.UUID;

import com.bodeul.core.auth.ApiErrorWriter;
import com.bodeul.core.auth.AppCheckTokenVerifier;
import com.bodeul.core.auth.AppUserRepository;
import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.auth.FirebaseAccountStatus;
import com.bodeul.core.auth.FirebaseTokenVerifier;
import com.bodeul.core.auth.ManagerDocumentApproval;
import com.bodeul.core.config.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = PreviewPaymentController.class, properties = {"bodeul.app-check.mode=observe", "bodeul.manager-matching.enabled=true",
        "bodeul.match-payment-preview.enabled=true"})
@Import({SecurityConfig.class, ApiErrorWriter.class, PreviewPaymentService.class, ManagerMatchService.class})
@ActiveProfiles({"database", "preview"})
class PreviewPaymentApiIntegrationTests {
    private static final String PATH = "/api/appointments/match-payment-preview";
    private static final UUID BOOKING = UUID.randomUUID();
    private static final String DEPOSIT = PATH + "/" + BOOKING + "/deposit";
    private static final String VALID = "{\"version\":1,\"expectedFinalPrice\":40000}";
    private static final AppUser PATIENT = new AppUser(UUID.randomUUID(), "patient-test", AppUserRole.PATIENT);
    private static final AppUser MANAGER = new AppUser(UUID.randomUUID(), "manager-test", AppUserRole.MANAGER);
    @Autowired MockMvc mvc;
    @MockitoBean FirebaseTokenVerifier auth;
    @MockitoBean AppCheckTokenVerifier appCheck;
    @MockitoBean AppUserRepository users;
    @MockitoBean FirebaseAccountStatus accounts;
    @MockitoBean ManagerDocumentApproval approval;
    @MockitoBean ManagerMatchRepository matches;
    @MockitoBean AppointmentService appointments;

    @BeforeEach
    void authenticate() {
        when(auth.verify("patient")).thenReturn(new FirebaseTokenVerifier.VerifiedToken(PATIENT.firebaseUid()));
        when(appCheck.verify("app")).thenReturn(new AppCheckTokenVerifier.VerifiedToken("test-app"));
        when(users.findByFirebaseUid(PATIENT.firebaseUid())).thenReturn(Optional.of(PATIENT));
        when(matches.previewAvailable()).thenReturn(true);
    }

    @Test
    void noRouteByDefaultOrInProductionEvenWhenPreviewIsAlsoActive() {
        for (String profiles : new String[]{"database", "production,database", "preview,database,production", "preview,database"}) {
            new ApplicationContextRunner().withUserConfiguration(PreviewPaymentController.class, PreviewPaymentService.class)
                    .withPropertyValues("spring.profiles.active=" + profiles,
                            PreviewPaymentService.PROPERTY + "=" + !profiles.equals("preview,database"))
                    .run(context -> {
                        assertThat(context).hasNotFailed();
                        assertThat(context).doesNotHaveBean(PreviewPaymentController.class);
                        assertThat(context).doesNotHaveBean(PreviewPaymentService.class);
                    });
        }
        var jdbc = mock(JdbcTemplate.class);
        var env = new MockEnvironment().withProperty(PreviewPaymentService.PROPERTY, "true")
                .withProperty("FIREBASE_PROJECT_ID", "not-the-dev-project");
        env.setActiveProfiles("database", "preview");
        assertThat(new ManagerMatchRepository(jdbc, env).previewAvailable()).isFalse();
        verifyNoInteractions(jdbc);
    }

    @Test
    void appCheckAndPatientRoleAreRequiredEvenWhenGlobalModeIsObserve() throws Exception {
        for (String path : new String[]{PATH, DEPOSIT}) {
            mvc.perform(post(path).header("Authorization", "Bearer patient").contentType("application/json").content(VALID))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").value("missing_app_check"));
        }
        when(users.findByFirebaseUid(PATIENT.firebaseUid())).thenReturn(Optional.of(MANAGER));
        mvc.perform(request(DEPOSIT, VALID)).andExpect(status().isForbidden());
        verifyNoInteractions(appointments, accounts, approval);
    }

    @Test
    void createUsesServerPathAndQuoteAndNeverFallsBackIfSchemaIsMissing() throws Exception {
        String body = """
                {"clientRequestId":"%s","hospitalAppointmentAt":"2030-05-05 12:00",
                 "pricePolicyVersion":"mvp-fixed-40000-v1","expectedFinalPrice":40000,
                 "paymentMethodCode":"CARD","paymentStatusCode":"AUTHORIZED"}
                """.formatted(UUID.randomUUID());
        when(matches.previewAvailable()).thenReturn(false, true);
        mvc.perform(request(PATH, body)).andExpect(status().isServiceUnavailable());
        verifyNoInteractions(appointments);
        var view = mock(AppointmentService.AppointmentView.class);
        when(view.id()).thenReturn(BOOKING);
        when(view.paymentStatusCode()).thenReturn("PREVIEW_MATCHING");
        when(appointments.createAppointment(eq(PATIENT), any())).thenReturn(view);
        mvc.perform(request(PATH, body)).andExpect(status().isCreated()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.paymentStatusCode").value("PREVIEW_MATCHING"));
        verify(appointments).createAppointment(eq(PATIENT), argThat(command -> command.previewPayment()
                && command.expectedFinalPrice() == 40000 && "CARD".equals(command.draft().paymentMethodCode())));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"version\":0,\"expectedFinalPrice\":-1}",
            "{\"version\":1.5,\"expectedFinalPrice\":40000}",
            "{\"version\":1,\"expectedFinalPrice\":40000,\"managerId\":null}",
            "{\"version\":1,\"expectedFinalPrice\":40000,\"paymentStatusCode\":\"AUTHORIZED\"}"})
    void depositDoesNotAcceptChangesToPaymentOrIdentity(String invalid) throws Exception {
        mvc.perform(request(DEPOSIT, invalid)).andExpect(status().isBadRequest());
        verifyNoInteractions(matches, appointments, accounts, approval);
    }

    @Test
    void depositRechecksManagerApprovalAndReturnsOnlyTheAppointmentId() throws Exception {
        when(matches.previewManager(BOOKING, PATIENT.id())).thenReturn(MANAGER.id());
        when(users.findById(MANAGER.id())).thenReturn(Optional.of(MANAGER));
        when(accounts.lookup(MANAGER.firebaseUid())).thenReturn(new FirebaseAccountStatus.Account(true, null));
        when(approval.approved(MANAGER.firebaseUid())).thenReturn(false, true);
        mvc.perform(request(DEPOSIT, VALID)).andExpect(status().isForbidden());
        verify(matches, never()).confirmPreviewDeposit(any(), any(), any(), anyLong(), anyInt());
        mvc.perform(request(DEPOSIT, VALID)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("{\"appointmentId\":\"" + BOOKING + "\"}", org.springframework.test.json.JsonCompareMode.STRICT));
        verify(matches).confirmPreviewDeposit(BOOKING, PATIENT.id(), MANAGER.id(), 1, 40000);
    }

    private MockHttpServletRequestBuilder request(String path, String body) {
        return post(path).header("Authorization", "Bearer patient").header("X-Firebase-AppCheck", "app")
                .contentType("application/json").content(body);
    }
}
