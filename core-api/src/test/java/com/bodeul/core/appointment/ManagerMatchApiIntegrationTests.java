package com.bodeul.core.appointment;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.bodeul.core.auth.AppCheckTokenVerifier;
import com.bodeul.core.auth.AppUserRepository;
import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.auth.FirebaseAccountStatus;
import com.bodeul.core.auth.FirebaseTokenVerifier;
import com.bodeul.core.auth.ManagerDocumentApproval;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"bodeul.app-check.mode=observe", "bodeul.manager-matching.enabled=true"})
@AutoConfigureMockMvc
@ActiveProfiles({"local", "manager-match-test"})
class ManagerMatchApiIntegrationTests {
    private static final UUID MANAGER = UUID.randomUUID();
    private static final UUID BOOKING = UUID.randomUUID();
    private static final UUID SESSION = UUID.randomUUID();
    private static final String PATH = "/api/appointments/manager-matches";
    private static final String UID = "manager-fixture";

    @Autowired MockMvc mvc;
    @MockitoBean FirebaseTokenVerifier auth;
    @MockitoBean AppCheckTokenVerifier appCheck;
    @MockitoBean AppUserRepository users;
    @MockitoBean FirebaseAccountStatus accounts;
    @MockitoBean ManagerDocumentApproval approval;
    @MockitoBean ManagerMatchRepository matches;

    @BeforeEach
    void manager() {
        when(auth.verify("valid")).thenReturn(new FirebaseTokenVerifier.VerifiedToken(UID));
        when(appCheck.verify("app")).thenReturn(new AppCheckTokenVerifier.VerifiedToken("test-app"));
        when(users.findByFirebaseUid(UID)).thenReturn(Optional.of(new AppUser(MANAGER, UID, AppUserRole.MANAGER)));
        when(accounts.lookup(UID)).thenReturn(new FirebaseAccountStatus.Account(true, null));
        when(approval.approved(UID)).thenReturn(true);
    }

    @Test
    void pendingDepositDoesNotReturnASession() throws Exception {
        when(matches.claim(BOOKING, MANAGER, 4)).thenReturn(null);
        mvc.perform(claim("{\"version\":4}")).andExpect(status().isOk())
                .andExpect(content().json("""
                        {"appointmentId":"%s","sessionId":null,"depositPending":true}
                        """.formatted(BOOKING), JsonCompareMode.STRICT));
    }

    @Test
    void evenInObserveModeBothOperationsRequireAUserAndAppCheck() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).header("Authorization", "Bearer valid"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").value("missing_app_check"));
        when(appCheck.verify("bad")).thenThrow(new AppCheckTokenVerifier.InvalidTokenException());
        mvc.perform(post(PATH + "/" + BOOKING).header("Authorization", "Bearer valid")
                        .header("X-Firebase-AppCheck", "bad").contentType("application/json").content("{\"version\":1}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").value("invalid_app_check"));
        verifyNoInteractions(matches);
    }

    @Test
    void noPatientFieldsInOfferAndOnlyServerIdentityInClaim() throws Exception {
        when(matches.list(MANAGER)).thenReturn(List.of(new ManagerMatchService.Offer(BOOKING, 4,
                "보들병원", "2030-04-20 10:00", "2030-04-20 10:30")));
        mvc.perform(verified(get(PATH))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {"offers":[{"id":"%s","version":4,"hospitalName":"보들병원",
                        "appointmentAt":"2030-04-20 10:00","hospitalAppointmentAt":"2030-04-20 10:30"}]}
                        """.formatted(BOOKING), JsonCompareMode.STRICT));
        when(matches.claim(BOOKING, MANAGER, 4)).thenReturn(SESSION);
        mvc.perform(claim("{\"version\":4}")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {"appointmentId":"%s","sessionId":"%s"}
                        """.formatted(BOOKING, SESSION), JsonCompareMode.STRICT));
        verify(matches).claim(BOOKING, MANAGER, 4);
    }

    private MockHttpServletRequestBuilder release() {
        return verified(post(PATH + "/" + BOOKING + "/release")).contentType("application/json")
                .content("""
                        {"version":4,"reasonCode":"TRANSPORT","memo":""}
                        """);
    }

    @Test
    void onlyApprovedManagerCanReturnAnAssignmentAndGetsNoPatientData() throws Exception {
        when(approval.approved(UID)).thenReturn(false);
        mvc.perform(release()).andExpect(status().isForbidden());
        verifyNoInteractions(matches);
        when(approval.approved(UID)).thenReturn(true);
        mvc.perform(release()).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {"appointmentId":"%s","status":"REQUESTED"}
                        """.formatted(BOOKING), JsonCompareMode.STRICT));
        verify(matches).release(BOOKING, MANAGER, new CancellationRequest(4, "TRANSPORT", ""));
    }

    @ParameterizedTest
    @ValueSource(strings = {"PATIENT", "GUARDIAN", "ADMIN"})
    void noOtherRoleCanUseTheManagerRoute(String role) throws Exception {
        when(users.findByFirebaseUid(UID)).thenReturn(Optional.of(new AppUser(MANAGER, UID, AppUserRole.valueOf(role))));
        mvc.perform(verified(get(PATH))).andExpect(status().isForbidden());
        mvc.perform(release()).andExpect(status().isForbidden());
        mvc.perform(claim("{\"version\":4}")).andExpect(status().isForbidden());
        verifyNoInteractions(accounts, approval, matches);
    }

    @Test
    void approvalAndAccountAreRecheckedAtClaimTime() throws Exception {
        mvc.perform(verified(get(PATH))).andExpect(status().isOk());
        when(approval.approved(UID)).thenReturn(false);
        mvc.perform(claim("{\"version\":4}")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("matching_forbidden"));
        when(approval.approved(UID)).thenReturn(true);
        when(accounts.lookup(UID)).thenReturn(new FirebaseAccountStatus.Account(false, null));
        mvc.perform(claim("{\"version\":4}")).andExpect(status().isForbidden());
        when(accounts.lookup(UID)).thenThrow(new FirebaseAccountStatus.UnavailableException());
        mvc.perform(claim("{\"version\":4}")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("matching_unavailable"));
        verify(matches).list(MANAGER);
        org.mockito.Mockito.verifyNoMoreInteractions(matches);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "null", "[]", "{\"version\":1.2}", "{\"version\":-1}",
            "{\"version\":\"1\"}", "{\"version\":9223372036854775808}", "{\"version\":0,\"managerId\":\"x\"}"})
    void refusesClientIdentityAndInvalidVersions(String body) throws Exception {
        mvc.perform(claim(body)).andExpect(status().isBadRequest());
        verifyNoInteractions(matches);
    }

    @Test
    void distinguishesConflictsAndDoesNotLeakInternalErrors() throws Exception {
        when(matches.claim(BOOKING, MANAGER, 4)).thenThrow(AppointmentException.matchTaken(),
                AppointmentException.versionConflict(), AppointmentException.matchUnavailable(),
                new DataAccessResourceFailureException("private detail"));
        for (String code : List.of("match_taken", "appointment_version_conflict", "match_unavailable")) {
            mvc.perform(claim("{\"version\":4}")).andExpect(status().isConflict())
                    .andExpect(header().string("Cache-Control", "no-store")).andExpect(jsonPath("$.error").value(code));
        }
        mvc.perform(claim("{\"version\":4}")).andExpect(status().isServiceUnavailable())
                .andExpect(content().string(not(containsString("private detail"))));
    }

    @Test
    void disabledByDefaultWithoutTouchingExternalServices() {
        var service = new ManagerMatchService(matches, accounts, approval, false);
        var actor = new AppUser(MANAGER, UID, AppUserRole.MANAGER);
        assertThatThrownBy(() -> service.list(actor)).isInstanceOf(AppointmentException.class);
        assertThatThrownBy(() -> service.claim(actor, BOOKING, 0)).isInstanceOf(AppointmentException.class);
        verifyNoInteractions(accounts, approval, matches);
    }

    private MockHttpServletRequestBuilder claim(String body) {
        return verified(post(PATH + "/" + BOOKING)).contentType("application/json").content(body);
    }

    private MockHttpServletRequestBuilder verified(MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer valid").header("X-Firebase-AppCheck", "app");
    }
}
