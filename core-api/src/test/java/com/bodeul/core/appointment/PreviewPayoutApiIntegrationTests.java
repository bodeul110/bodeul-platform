package com.bodeul.core.appointment;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.bodeul.core.appointment.PreviewPayoutRepository.Wallet;
import com.bodeul.core.auth.ManagerDocumentApproval;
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

@WebMvcTest(controllers = PreviewPayoutController.class,
        properties = {"bodeul.app-check.mode=observe", "bodeul.manager-matching.enabled=true",
                "bodeul.match-payment-preview.enabled=true", "bodeul.care-details-preview.enabled=true"})
@Import({SecurityConfig.class, ApiErrorWriter.class, ManagerMatchService.class})
@ActiveProfiles({"database", "preview"})
class PreviewPayoutApiIntegrationTests {
    private static final String PATH = "/api/appointments/manager-matches/preview-payouts";
    private static final AppUser MANAGER = new AppUser(UUID.randomUUID(), "test-manager", AppUserRole.MANAGER);
    private static final AppUser PATIENT = new AppUser(UUID.randomUUID(), "test-patient", AppUserRole.PATIENT);
    private static final AppUser GUARDIAN = new AppUser(UUID.randomUUID(), "test-guardian", AppUserRole.GUARDIAN);
    private static final String REQUEST = """
            {"revision":1,"bank":"BLUE","amount":1000}
            """;
    @Autowired MockMvc mvc;
    @MockitoBean FirebaseTokenVerifier auth;
    @MockitoBean AppCheckTokenVerifier check;
    @MockitoBean AppUserRepository users;
    @MockitoBean FirebaseAccountStatus accounts;
    @MockitoBean ManagerDocumentApproval approvals;
    @MockitoBean ManagerMatchRepository matches;
    @MockitoBean PreviewPayoutRepository repository;

    @BeforeEach
    void setup() {
        when(check.verify("app")).thenReturn(new AppCheckTokenVerifier.VerifiedToken("test-app"));
        for (AppUser user : List.of(MANAGER, PATIENT, GUARDIAN)) {
            when(auth.verify(user.firebaseUid())).thenReturn(new FirebaseTokenVerifier.VerifiedToken(user.firebaseUid()));
            when(users.findByFirebaseUid(user.firebaseUid())).thenReturn(Optional.of(user));
        }
        when(accounts.lookup(MANAGER.firebaseUid())).thenReturn(new FirebaseAccountStatus.Account(true, null));
        when(approvals.approved(MANAGER.firebaseUid())).thenReturn(true);
    }

    @Test
    void approvedManagerAndAppCheckRequiredOnBothRoutes() throws Exception {
        for (var req : List.of(get(PATH), post(PATH).contentType("application/json").content(REQUEST))) {
            mvc.perform(req.header("Authorization", "Bearer " + MANAGER.firebaseUid())).andExpect(status().isUnauthorized());
        }
        for (AppUser denied : List.of(PATIENT, GUARDIAN)) {
            mvc.perform(as(denied, get(PATH))).andExpect(status().isForbidden());
            mvc.perform(as(denied, post(PATH).content(REQUEST))).andExpect(status().isForbidden());
        }
        when(approvals.approved(MANAGER.firebaseUid())).thenReturn(false);
        mvc.perform(as(MANAGER, post(PATH).content(REQUEST))).andExpect(status().isForbidden());
        when(accounts.lookup(MANAGER.firebaseUid())).thenThrow(new FirebaseAccountStatus.UnavailableException());
        mvc.perform(as(MANAGER, get(PATH))).andExpect(status().isServiceUnavailable());
        verifyNoInteractions(repository);
    }

    @Test
    void ownWalletAndPendingRequestOnly() throws Exception {
        when(repository.read(MANAGER.id())).thenReturn(new Wallet(0, null, List.of()));
        mvc.perform(as(MANAGER, get(PATH))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.revision").value(0));
        when(repository.save(MANAGER.id(), 0, "BLUE", 0)).thenReturn(new Wallet(1, "BLUE", List.of()));
        mvc.perform(as(MANAGER, post(PATH).content("{\"revision\":0,\"bank\":\"BLUE\"}")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.bank").value("BLUE"));
        when(repository.save(MANAGER.id(), 1, "BLUE", 1000)).thenReturn(
                new Wallet(2, "BLUE", List.of(new PreviewPayoutRepository.Withdrawal(1000, "BLUE", 90L, 0L))))
                .thenThrow(AppointmentException.payoutConflict());
        mvc.perform(as(MANAGER, post(PATH).content(REQUEST))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {"revision":2,"bank":"BLUE","history":[{"amount":1000,"bank":"BLUE","requestedAt":90,"confirmedAt":0}]}
                        """, JsonCompareMode.STRICT));
        mvc.perform(as(MANAGER, post(PATH).content(REQUEST))).andExpect(status().isConflict());
    }

    @Test
    void noOtherActorRealBankOrSelfApproval() throws Exception {
        mvc.perform(as(MANAGER, get(PATH).param("manager", "other"))).andExpect(status().isBadRequest());
        for (String body : List.of("{}", REQUEST.replace("BLUE", "other"), REQUEST.replace("1000", "-1000"),
                REQUEST.replace("1000", "0"), REQUEST.replace("1000", "1000.1"), REQUEST.replace("1000", "1500"),
                REQUEST.replace("1000", "9223372036854775808"), REQUEST.replace("1000", "\"1000\""),
                REQUEST.replace("}", ",\"userId\":\"other\"}"), REQUEST.replace("}", ",\"confirmedAt\":111}"))) {
            mvc.perform(as(MANAGER, post(PATH).content(body))).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(accounts, repository);
    }

    @Test
    void noProductionOrPartiallyEnabledRoute() {
        var runner = new ApplicationContextRunner().withUserConfiguration(PreviewPayoutController.class, PreviewPayoutRepository.class);
        for (String profiles : List.of("production,database", "preview,production,database", "database", "preview", "preview,database")) {
            for (String disabled : List.of("none", PreviewPaymentService.PROPERTY, PreviewCareDetailsService.PROPERTY,
                    "bodeul.manager-matching.enabled")) {
                if ("preview,database".equals(profiles) && "none".equals(disabled)) continue;
                runner.withPropertyValues("spring.profiles.active=" + profiles,
                        PreviewPaymentService.PROPERTY + "=" + !disabled.equals(PreviewPaymentService.PROPERTY),
                        PreviewCareDetailsService.PROPERTY + "=" + !disabled.equals(PreviewCareDetailsService.PROPERTY),
                        "bodeul.manager-matching.enabled=" + !disabled.equals("bodeul.manager-matching.enabled"))
                        .run(ctx -> {
                            assertThat(ctx).hasNotFailed();
                            assertThat(ctx).doesNotHaveBean(PreviewPayoutController.class);
                            assertThat(ctx).doesNotHaveBean(PreviewPayoutRepository.class);
                        });
            }
        }
    }

    private static MockHttpServletRequestBuilder as(AppUser user, MockHttpServletRequestBuilder req) {
        return req.header("Authorization", "Bearer " + user.firebaseUid())
                .header("X-Firebase-AppCheck", "app").contentType("application/json");
    }
}
