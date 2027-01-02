package com.bodeul.core.appointment;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.bodeul.core.auth.AppCheckTokenVerifier;
import com.bodeul.core.auth.AppUserRepository;
import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.auth.FirebaseTokenVerifier;
import com.bodeul.core.consent.GuardianBookingApprovalService;
import com.bodeul.core.consent.GuardianBookingApprovalService.ApprovalView;
import com.bodeul.core.consent.GuardianBookingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"local", "guardian-booking-test"})
@Import(GuardianBookingApiIntegrationTests.Configuration.class)
class GuardianBookingApiIntegrationTests {
    private static final String BASE = "/api/appointments/guardian-booking";
    private static final AppUser PATIENT = new AppUser(UUID.randomUUID(), "patient", AppUserRole.PATIENT);
    private static final AppUser GUARDIAN = new AppUser(UUID.randomUUID(), "guardian", AppUserRole.GUARDIAN);
    private static final UUID REQUEST = UUID.randomUUID();
    private static final UUID GRANT = UUID.randomUUID();
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private GuardianBookingService service;
    @Autowired private GuardianBookingApprovalService approvals;
    @Autowired private GuardianBookingDraftService drafts;
    @Autowired private Environment environment;

    @BeforeEach
    void resetMocks() { reset(service, approvals, drafts); }

    @Test
    void featureFlagIsOffByDefault() {
        assertThat(environment.getProperty("bodeul.guardian-booking.enabled", Boolean.class)).isFalse();
    }

    @Test
    void authenticationIsRequiredForEveryEndpoint() throws Exception {
        for (String path : new String[]{"/preview", "/approvals", "/create",
                "/guardians/" + GUARDIAN.id() + "/requests/" + REQUEST + "/revoke"}) {
            mvc.perform(post(BASE + path).contentType(MediaType.APPLICATION_JSON).content(body().toString()))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(get(metadataPath())).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + "/drafts")).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + "/receipts")).andExpect(status().isUnauthorized());
        mvc.perform(get(draftPath())).andExpect(status().isUnauthorized());
        for (String path : new String[]{BASE + "/drafts", BASE + "/drafts/with-hospital-time", draftPath() + "/approvals",
                BASE + "/drafts/preview-with-care", draftPath() + "/preview-approvals", draftPath() + "/create"}) {
            mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body().toString()))
                    .andExpect(status().isUnauthorized());
        }
        verifyNoInteractions(service, approvals, drafts);
    }

    @Test void previewDraftAndPatientApprovalRequireAttestationAndDoNotRepeatCareDetails() throws Exception {
        String submit = BASE + "/drafts/preview-with-care";
        String approve = draftPath() + "/preview-approvals";
        var request = body();
        ((ObjectNode) request.get("appointment")).put("hospitalAppointmentAt", "2026-10-01 09:30")
                .put("paymentMethodCode", "BANK_TRANSFER");
        request.putObject("careDetails").put("sex", "FEMALE").put("age", 72)
                .put("heightCm", 161).put("weightKg", 52).put("emergencyPhone", "01000000000")
                .putArray("questions").add("합성 질문");
        String decision = "{\"expectedVersion\":0,\"adultPatientConfirmed\":true}";
        for (String path : new String[]{submit, approve}) {
            mvc.perform(post(path).header("Authorization", path.equals(submit) ? "Bearer guardian" : "Bearer patient")
                            .contentType(MediaType.APPLICATION_JSON).content(path.equals(submit) ? request.toString() : decision))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").value("missing_app_check"));
        }
        for (String invalid : new String[]{"null", "true", "0", "\"false\""}) {
            request.set("adultGuardianship", mapper.readTree(invalid));
            mvc.perform(post(submit).header("Authorization", "Bearer guardian").header("X-Firebase-AppCheck", "test-app")
                            .contentType(MediaType.APPLICATION_JSON).content(request.toString()))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(drafts);
        request.put("adultGuardianship", false);
        request.remove("guardianUserId");
        when(drafts.submit(eq(GUARDIAN), eq(PATIENT.id()), any())).thenReturn(
                new GuardianBookingDraftRepository.DraftSummary(PATIENT.id(), GUARDIAN.id(), REQUEST,
                        Instant.parse("2026-10-28T00:00:00Z"), Instant.parse("2026-10-29T00:00:00Z")));
        mvc.perform(post(submit).header("Authorization", "Bearer guardian").header("X-Firebase-AppCheck", "test-app")
                        .contentType(MediaType.APPLICATION_JSON).content(request.toString()))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.clientRequestId").value(REQUEST.toString()))
                .andExpect(jsonPath("$.careDetails").doesNotExist()).andExpect(jsonPath("$.appointment").doesNotExist());
        verify(drafts).submit(eq(GUARDIAN), eq(PATIENT.id()), argThat(c ->
                c.previewPayment() && c.careDetails().age() == 72 && c.careDetails().questions().contains("합성 질문")));
        when(drafts.grant(PATIENT, GUARDIAN.id(), REQUEST, 0L, true, true)).thenReturn(view());
        mvc.perform(post(approve).header("Authorization", "Bearer patient").header("X-Firebase-AppCheck", "test-app")
                        .contentType(MediaType.APPLICATION_JSON).content(decision))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.grantId").value(GRANT.toString()))
                .andExpect(jsonPath("$.careDetails").doesNotExist());
        verify(drafts).grant(PATIENT, GUARDIAN.id(), REQUEST, 0L, true, true);
    }

    @Test
    void twoTimeDraftRequiresExplicitHospitalTimeAndBindsGuardianToPrincipal() throws Exception {
        String path = BASE + "/drafts/with-hospital-time";
        var request = body().put("guardianUserId", UUID.randomUUID().toString());
        mvc.perform(post(path).header("Authorization", "Bearer guardian")
                        .contentType(MediaType.APPLICATION_JSON).content(request.toString()))
                .andExpect(status().isBadRequest()).andExpect(header().string("Cache-Control", "no-store"));
        ((ObjectNode) request.get("appointment")).put("hospitalAppointmentAt", "2026-10-01 09:30");
        mvc.perform(post(path).header("Authorization", "Bearer guardian")
                        .contentType(MediaType.APPLICATION_JSON).content(request.toString()))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
        verify(drafts).submit(eq(GUARDIAN), eq(PATIENT.id()), org.mockito.ArgumentMatchers.argThat(
                value -> "2026-10-01 09:30".equals(value.draft().hospitalAppointmentAt())));
    }

    @Test
    void draftSubmissionAndRetrievalUsePrincipalAndNoStore() throws Exception {
        var summary = new GuardianBookingDraftRepository.DraftSummary(PATIENT.id(), GUARDIAN.id(), REQUEST,
                Instant.parse("2026-10-28T00:00:00Z"), Instant.parse("2026-10-29T00:00:00Z"));
        when(drafts.submit(eq(GUARDIAN), eq(PATIENT.id()), any())).thenReturn(summary);
        when(drafts.list(PATIENT)).thenReturn(java.util.List.of(summary));
        var display = new GuardianBookingService.ParticipantDisplay("테스트", "***-****-1234");
        when(drafts.get(PATIENT, GUARDIAN.id(), REQUEST)).thenReturn(new GuardianBookingDraftService.DraftView(
                summary, GuardianBookingTestFixtures.command(REQUEST, summary.expiresAt()), display, display));
        mvc.perform(post(BASE + "/drafts").header("Authorization", "Bearer guardian")
                        .contentType(MediaType.APPLICATION_JSON).content(body().put("guardianUserId", UUID.randomUUID().toString()).toString()))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.guardianUserId").value(GUARDIAN.id().toString()))
                .andExpect(jsonPath("$.appointment").doesNotExist());
        mvc.perform(get(BASE + "/drafts").header("Authorization", "Bearer patient"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$[0].clientRequestId").value(REQUEST.toString()))
                .andExpect(jsonPath("$[0].appointment").doesNotExist());
        mvc.perform(get(draftPath()).header("Authorization", "Bearer patient"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.guardian.maskedPhone").value("***-****-1234"))
                .andExpect(jsonPath("$.guardian.email").doesNotExist())
                .andExpect(jsonPath("$.guardian.phone").doesNotExist());
        verify(drafts).submit(eq(GUARDIAN), eq(PATIENT.id()), any());
    }

    @Test
    void receiptListIsPrivateReadOnlyAndContainsOnlyThreeIdentifiers() throws Exception {
        var receipt = new GuardianBookingDraftRepository.ReceiptSummary(REQUEST, UUID.randomUUID(), "TEST-419");
        when(drafts.recentReceipts(GUARDIAN, REQUEST)).thenReturn(java.util.List.of(receipt));
        String json = mvc.perform(get(BASE + "/receipts").queryParam("clientRequestId", REQUEST.toString()).header("Authorization", "Bearer guardian"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$[0].clientRequestId").value(REQUEST.toString()))
                .andExpect(jsonPath("$[0].appointmentId").value(receipt.appointmentId().toString()))
                .andExpect(jsonPath("$[0].publicCode").value("TEST-419"))
                .andReturn().getResponse().getContentAsString();
        assertThat(mapper.readTree(json).get(0).size()).isEqualTo(3);
        verify(drafts).recentReceipts(GUARDIAN, REQUEST);
        verifyNoMoreInteractions(drafts);
        verifyNoInteractions(service, approvals);
    }

    @Test
    void storedActionsAcceptOnlyReferenceVersionAndConsentNotReplacementBody() throws Exception {
        when(drafts.grant(PATIENT, GUARDIAN.id(), REQUEST, 0, true)).thenReturn(view());
        when(drafts.create(GUARDIAN, GUARDIAN.id(), REQUEST, GRANT, 1))
                .thenReturn(new GuardianBookingService.Receipt(UUID.randomUUID(), "TEST"));
        mvc.perform(post(draftPath() + "/approvals").header("Authorization", "Bearer patient")
                        .contentType(MediaType.APPLICATION_JSON).content(body().toString()))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
        String json = mvc.perform(post(draftPath() + "/create").header("Authorization", "Bearer guardian")
                        .contentType(MediaType.APPLICATION_JSON).content(body().toString()))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
        assertThat(mapper.readTree(json).size()).isEqualTo(2);
        verify(drafts).grant(PATIENT, GUARDIAN.id(), REQUEST, 0, true);
        verify(drafts).create(GUARDIAN, GUARDIAN.id(), REQUEST, GRANT, 1);
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"expectedVersion\":\"1\",\"adultPatientConfirmed\":true}",
            "{\"expectedVersion\":1,\"adultPatientConfirmed\":\"true\"}", "null"})
    void storedApprovalInputsAreStrict(String body) throws Exception {
        mvc.perform(post(draftPath() + "/approvals").header("Authorization", "Bearer patient")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(header().string("Cache-Control", "no-store"));
        verifyNoInteractions(drafts);
    }

    @Test
    void unavailableOrExpiredDraftHasSanitizedNoStoreResponse() throws Exception {
        when(drafts.get(PATIENT, GUARDIAN.id(), REQUEST)).thenThrow(GuardianBookingException.draftNotFound())
                .thenThrow(new DataAccessResourceFailureException("secret original"));
        for (int code : new int[]{404, 503}) {
            String json = mvc.perform(get(draftPath()).header("Authorization", "Bearer patient"))
                    .andExpect(status().is(code)).andExpect(header().string("Cache-Control", "no-store"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(json).doesNotContain("secret original");
        }
    }

    @Test
    void grantUsesAuthenticatedPrincipalAndIgnoresClientAuthorityFields() throws Exception {
        when(service.grant(eq(PATIENT), eq(GUARDIAN.id()), any(), eq(0L), eq(true))).thenReturn(view());
        ObjectNode body = body().put("actorUserId", GUARDIAN.id().toString()).put("role", "SUPER_ADMIN")
                .put("fingerprint", "forged").put("policyVersion", "forged").put("expiresAt", "2999-01-01T00:00:00Z");
        mvc.perform(post(BASE + "/approvals").header("Authorization", "Bearer patient")
                        .contentType(MediaType.APPLICATION_JSON).content(body.toString()))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.grantId").value(GRANT.toString()))
                .andExpect(jsonPath("$.requestFingerprint").doesNotExist());
        verify(service).grant(eq(PATIENT), eq(GUARDIAN.id()), argThat(command -> command.clientRequestId().equals(REQUEST)
                && command.expectedFinalPrice() == 40000), eq(0L), eq(true));
    }

    @Test
    void creationResponseHasOnlyReceiptAndNoPatientOrAppointmentDetails() throws Exception {
        UUID appointment = UUID.randomUUID();
        when(service.create(eq(GUARDIAN), eq(PATIENT.id()), eq(GRANT), eq(1L), any()))
                .thenReturn(new GuardianBookingService.Receipt(appointment, "TEST0001"));
        String json = mvc.perform(post(BASE + "/create").header("Authorization", "Bearer guardian")
                        .contentType(MediaType.APPLICATION_JSON).content(body().toString()))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.appointmentId").value(appointment.toString()))
                .andReturn().getResponse().getContentAsString();
        assertThat(mapper.readTree(json).size()).isEqualTo(2);
        assertThat(json).doesNotContain("hospital", "patient", "phone", "status", "fingerprint");
    }

    @Test
    void metadataRevokeAndPreviewAreNoStoreAndUsePrincipal() throws Exception {
        when(approvals.get(PATIENT, PATIENT.id(), GUARDIAN.id(), REQUEST)).thenReturn(view());
        when(approvals.revoke(PATIENT, GUARDIAN.id(), REQUEST, 1)).thenReturn(view());
        when(service.preview(eq(PATIENT), eq(GUARDIAN.id()), any())).thenReturn(
                GuardianBookingTestFixtures.command(REQUEST, Instant.parse("2026-10-01T00:00:00Z")));
        mvc.perform(get(metadataPath()).header("Authorization", "Bearer patient"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.revocationOnly").value(false));
        mvc.perform(post(BASE + "/guardians/" + GUARDIAN.id() + "/requests/" + REQUEST + "/revoke")
                        .header("Authorization", "Bearer patient").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":1}"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(post(BASE + "/preview").header("Authorization", "Bearer patient")
                        .contentType(MediaType.APPLICATION_JSON).content(body().toString()))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
        verify(approvals).revoke(PATIENT, GUARDIAN.id(), REQUEST, 1);
    }

    @Test
    void recoveryMetadataCarriesExplicitModeWithoutAddingParticipantDetails() throws Exception {
        when(approvals.get(PATIENT, PATIENT.id(), GUARDIAN.id(), REQUEST)).thenReturn(
                new ApprovalView(GRANT, 1, "adult-patient-guardian-booking-v1",
                        Instant.parse("2026-10-01T00:00:00Z"), Instant.parse("2026-10-02T00:00:00Z"), null, true, true));
        String json = mvc.perform(get(metadataPath()).header("Authorization", "Bearer patient"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.revocationOnly").value(true))
                .andExpect(jsonPath("$.grantId").value(GRANT.toString()))
                .andReturn().getResponse().getContentAsString();
        assertThat(mapper.readTree(json).size()).isEqualTo(8);
        assertThat(json).doesNotContain("firebaseUid", "phone", "email", "fingerprint", "draft");
        verify(approvals).get(PATIENT, PATIENT.id(), GUARDIAN.id(), REQUEST);
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"1\"", "1.5", "true", "9223372036854775808"})
    void versionMustBeIntegralAndWithinLongRange(String version) throws Exception {
        ObjectNode body = body();
        body.set("expectedVersion", mapper.readTree(version));
        mvc.perform(post(BASE + "/approvals").header("Authorization", "Bearer patient")
                        .contentType(MediaType.APPLICATION_JSON).content(body.toString()))
                .andExpect(status().isBadRequest()).andExpect(header().string("Cache-Control", "no-store"));
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"true\"", "1", "{}"})
    void adultConfirmationCannotBeCoerced(String confirmation) throws Exception {
        ObjectNode body = body();
        body.set("adultPatientConfirmed", mapper.readTree(confirmation));
        mvc.perform(post(BASE + "/approvals").header("Authorization", "Bearer patient")
                        .contentType(MediaType.APPLICATION_JSON).content(body.toString()))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void malformedUuidPriceAndNullBodyDoNotCallService() throws Exception {
        ObjectNode invalidId = body().put("guardianUserId", "not-a-uuid");
        ObjectNode invalidPrice = body();
        ((ObjectNode) invalidPrice.get("appointment")).put("expectedFinalPrice", 40000.5);
        for (String json : new String[]{invalidId.toString(), invalidPrice.toString(), "null"}) {
            mvc.perform(post(BASE + "/approvals").header("Authorization", "Bearer patient")
                            .contentType(MediaType.APPLICATION_JSON).content(json))
                    .andExpect(status().isBadRequest()).andExpect(header().string("Cache-Control", "no-store"));
        }
        verifyNoInteractions(service);
    }

    @Test
    void disabledConflictAndDatabaseFailureHaveSanitizedErrors() throws Exception {
        when(service.grant(any(), any(), any(), anyLong(), anyBoolean()))
                .thenThrow(GuardianBookingException.disabled())
                .thenThrow(GuardianBookingException.conflict())
                .thenThrow(new DataAccessResourceFailureException("secret SQL endpoint"));
        for (int code : new int[]{403, 409, 503}) {
            String response = mvc.perform(post(BASE + "/approvals").header("Authorization", "Bearer patient")
                            .contentType(MediaType.APPLICATION_JSON).content(body().toString()))
                    .andExpect(status().is(code)).andExpect(header().string("Cache-Control", "no-store"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(response).doesNotContain("secret", "SQL", "endpoint");
        }
    }

    private ObjectNode body() {
        ObjectNode appointment = mapper.valueToTree(GuardianBookingTestFixtures.command(
                REQUEST, Instant.parse("2026-10-01T00:00:00Z")).draft());
        appointment.put("clientRequestId", REQUEST.toString()).put("pricePolicyVersion", AppointmentPricePolicy.VERSION)
                .put("expectedFinalPrice", 40000);
        ObjectNode body = mapper.createObjectNode().put("guardianUserId", GUARDIAN.id().toString())
                .put("patientUserId", PATIENT.id().toString()).put("grantId", GRANT.toString())
                .put("expectedVersion", 0).put("approvalVersion", 1).put("adultPatientConfirmed", true);
        body.set("appointment", appointment);
        return body;
    }

    private String metadataPath() {
        return BASE + "/patients/" + PATIENT.id() + "/guardians/" + GUARDIAN.id() + "/requests/" + REQUEST;
    }
    private String draftPath() { return BASE + "/drafts/guardians/" + GUARDIAN.id() + "/requests/" + REQUEST; }
    private ApprovalView view() { return new ApprovalView(GRANT, 1, "adult-patient-guardian-booking-v1", null, null, null, true, false); }

    @TestConfiguration(proxyBeanMethods = false)
    static class Configuration {
        @Bean @Primary FirebaseTokenVerifier bookingTokenVerifier() { return token -> new FirebaseTokenVerifier.VerifiedToken(token); }
        @Bean @Primary AppCheckTokenVerifier bookingAppCheckVerifier() { return token -> new AppCheckTokenVerifier.VerifiedToken("test-app"); }
        @Bean AppUserRepository bookingUsers() {
            return uid -> uid.equals("patient") ? Optional.of(PATIENT) : uid.equals("guardian") ? Optional.of(GUARDIAN) : Optional.empty();
        }
        @Bean GuardianBookingService bookingService() { return mock(GuardianBookingService.class); }
        @Bean GuardianBookingApprovalService bookingApprovals() { return mock(GuardianBookingApprovalService.class); }
        @Bean GuardianBookingDraftService bookingDrafts() { return mock(GuardianBookingDraftService.class); }
    }
}
