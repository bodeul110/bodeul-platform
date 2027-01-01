package com.bodeul.core.appointment;

import java.util.List;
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
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = {AppointmentController.class, PreviewCareDetailsController.class},
        properties = {"bodeul.app-check.mode=observe", "bodeul.manager-matching.enabled=true",
                "bodeul.match-payment-preview.enabled=true", "bodeul.care-details-preview.enabled=true"})
@Import({SecurityConfig.class, ApiErrorWriter.class, PreviewPaymentService.class,
        ManagerMatchService.class, PreviewCareDetailsService.class})
@ActiveProfiles({"database", "preview"})
class PreviewCareDetailsApiIntegrationTests {
    private static final UUID BOOKING = UUID.randomUUID();
    private static final String LIST = "/api/appointments";
    private static final String DETAIL = LIST + "/" + BOOKING;
    private static final String READ = DETAIL + "?includeCareDetails=true";
    private static final String CREATE = LIST + "/match-payment-preview/with-care-details";
    private static final String UPDATE = DETAIL + "/care-details";
    private static final AppUser PATIENT = new AppUser(UUID.randomUUID(), "patient-test", AppUserRole.PATIENT);
    private static final AppUser GUARDIAN = new AppUser(UUID.randomUUID(), "guardian-test", AppUserRole.GUARDIAN);
    private static final AppUser MANAGER = new AppUser(UUID.randomUUID(), "manager-test", AppUserRole.MANAGER);
    private static final String DETAILS = """
            {"sex":"FEMALE","age":30,"heightCm":150,"weightKg":50,
             "questions":["  검사 시간  ","복약 안내"],"emergencyPhone":"01000000000"}
            """;
    private static final String BODY = """
            {"clientRequestId":"%s","hospitalAppointmentAt":"2030-05-05 12:00",
             "pricePolicyVersion":"mvp-fixed-40000-v1","expectedFinalPrice":40000,
             "paymentMethodCode":"CARD","careDetails":%s}
            """.formatted(UUID.randomUUID(), DETAILS);
    private static final String EDIT = """
            {"version":2,"specialNotes":"","patientConditionSummary":"검사 예정","medicationSummary":"",
             "careDetails":%s}
            """.formatted(DETAILS);
    private static final PreviewCareDetails CARE = new PreviewCareDetails(
            "FEMALE", 30, 150, 50, List.of("검사 시간", "복약 안내"), "01000000000");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @MockitoBean FirebaseTokenVerifier auth;
    @MockitoBean AppCheckTokenVerifier appCheck;
    @MockitoBean AppUserRepository users;
    @MockitoBean FirebaseAccountStatus accounts;
    @MockitoBean ManagerDocumentApproval approval;
    @MockitoBean ManagerMatchRepository matches;
    @MockitoBean AppointmentService appointments;
    @MockitoBean PreviewCareDetailsRepository care;
    private AppointmentService.AppointmentView view;

    @BeforeEach
    void setUp() {
        when(appCheck.verify("app")).thenReturn(new AppCheckTokenVerifier.VerifiedToken("test-app"));
        for (var user : List.of(PATIENT, GUARDIAN, MANAGER)) {
            when(auth.verify(user.firebaseUid())).thenReturn(new FirebaseTokenVerifier.VerifiedToken(user.firebaseUid()));
            when(users.findByFirebaseUid(user.firebaseUid())).thenReturn(Optional.of(user));
        }
        when(matches.previewAvailable()).thenReturn(true);
        when(care.available()).thenReturn(true);
        view = mock(AppointmentService.AppointmentView.class);
        when(view.id()).thenReturn(BOOKING);
        when(view.patientUserId()).thenReturn(PATIENT.id());
        when(view.managerUserId()).thenReturn(MANAGER.id());
        when(view.status()).thenReturn("MATCHED");
        when(view.paymentStatusCode()).thenReturn("PREVIEW_CARD_SIMULATED");
        when(appointments.getAppointment(any(), eq(BOOKING))).thenReturn(view);
        when(care.read(eq(view), any())).thenReturn(Optional.of(CARE));
    }

    @Test
    void noRoutesOrStorageOutsideOptedInPaymentPreview() {
        // 설정 누락도 검증하므로 배포 러너에 설정된 환경 변수는 이 테스트 컨텍스트에서만 제외한다.
        var isolated = new ApplicationContextRunner()
                .withInitializer(context -> context.getEnvironment().getPropertySources()
                        .remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME))
                .withUserConfiguration(PreviewCareDetailsController.class, PreviewCareDetailsService.class,
                        PreviewCareDetailsRepository.class, PreviewManagerController.class,
                        PreviewManagerService.class, PreviewManagerRepository.class);
        for (String profiles : List.of("database", "production,database", "preview,database,production", "preview,database")) {
            for (boolean payments : List.of(false, true)) {
                var runner = isolated
                        .withPropertyValues("spring.profiles.active=" + profiles, PreviewPaymentService.PROPERTY + "=" + payments);
                if (!profiles.equals("preview,database") || !payments) {
                    runner = runner.withPropertyValues(PreviewCareDetailsService.PROPERTY + "=true");
                }
                runner.run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(PreviewCareDetailsController.class);
                    assertThat(context).doesNotHaveBean(PreviewCareDetailsService.class);
                    assertThat(context).doesNotHaveBean(PreviewCareDetailsRepository.class);
                    assertThat(context).doesNotHaveBean(PreviewManagerController.class);
                    assertThat(context).doesNotHaveBean(PreviewManagerService.class);
                    assertThat(context).doesNotHaveBean(PreviewManagerRepository.class);
                });
            }
        }
    }

    @Test
    void explicitlyDisabledCareDetailsStayOffWithPaymentPreview() {
        new ApplicationContextRunner()
                .withUserConfiguration(PreviewCareDetailsController.class, PreviewCareDetailsService.class,
                        PreviewCareDetailsRepository.class)
                .withPropertyValues("spring.profiles.active=preview,database", PreviewPaymentService.PROPERTY + "=true",
                        PreviewCareDetailsService.PROPERTY + "=false")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(PreviewCareDetailsController.class);
                    assertThat(context).doesNotHaveBean(PreviewCareDetailsService.class);
                    assertThat(context).doesNotHaveBean(PreviewCareDetailsRepository.class);
                });
    }

    @Test
    void sensitiveRequestsRequireAppCheckEvenInObserveMode() throws Exception {
        for (var request : List.of(post(CREATE), put(UPDATE), get(READ))) {
            mvc.perform(request.header("Authorization", "Bearer " + PATIENT.firebaseUid()))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").value("missing_app_check"));
        }
        verifyNoInteractions(appointments, care);
    }

    @Test
    void onlyPatientCanWriteWithPaymentAndSchemaAvailable() throws Exception {
        mvc.perform(as(GUARDIAN, post(CREATE)).content(BODY)).andExpect(status().isForbidden());
        mvc.perform(as(MANAGER, put(UPDATE)).content(EDIT)).andExpect(status().isForbidden());
        when(care.available()).thenReturn(false);
        mvc.perform(as(PATIENT, post(CREATE)).content(BODY)).andExpect(status().isServiceUnavailable());
        mvc.perform(as(PATIENT, put(UPDATE)).content(EDIT)).andExpect(status().isServiceUnavailable());
        verifyNoInteractions(appointments);
        mvc.perform(as(PATIENT, get(READ))).andExpect(status().isOk()).andExpect(jsonPath("$.careDetails").doesNotExist());
    }

    @Test
    void createNormalizesQuestionsAndReturnsCurrentDetailsOnRetry() throws Exception {
        when(appointments.createAppointment(eq(PATIENT), any())).thenReturn(view);
        when(care.read(view, PATIENT.id())).thenReturn(Optional.of(
                new PreviewCareDetails("FEMALE", 30, 150, 50, List.of("수정한 질문"), "01000000001")));
        mvc.perform(as(PATIENT, post(CREATE)).content(BODY)).andExpect(status().isCreated())
                .andExpect(header().string("Location", DETAIL)).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.id").value(BOOKING.toString()))
                .andExpect(jsonPath("$.careDetails.questions[0]").value("수정한 질문"))
                .andExpect(jsonPath("$.careDetails.emergencyPhone").value("01000000001"));
        verify(appointments).createAppointment(eq(PATIENT), argThat(command -> command.previewPayment()
                && command.expectedFinalPrice() == 40000 && command.careDetails().equals(CARE)));
    }

    @Test
    void updateUsesVersionedInstructionsAndRejectsChangesToOtherFields() throws Exception {
        ObjectNode extraField = mapper.readValue(EDIT, ObjectNode.class).putNull("managerId");
        mvc.perform(as(PATIENT, put(UPDATE)).content(extraField.toString()))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(appointments);
        when(appointments.updateInstructions(eq(PATIENT), eq(BOOKING), any())).thenReturn(view);
        mvc.perform(as(PATIENT, put(UPDATE)).content(EDIT)).andExpect(status().isOk())
                .andExpect(jsonPath("$.careDetails.questions[0]").value("검사 시간"))
                .andExpect(jsonPath("$.careDetails.questions[1]").value("복약 안내"));
        verify(appointments).updateInstructions(PATIENT, BOOKING,
                new AppointmentService.UpdateInstructionsCommand(2, "검사 예정", "", ""));
        verify(care).update(view, PATIENT.id(), CARE);
        doThrow(AppointmentException.stateConflict()).when(care).update(eq(view), eq(PATIENT.id()), any());
        var changed = mapper.readValue(EDIT, ObjectNode.class);
        ((ObjectNode) changed.get("careDetails")).put("age", 31);
        mvc.perform(as(PATIENT, put(UPDATE)).content(changed.toString()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.careDetails").doesNotExist());
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"sex\":1", "\"age\":0", "\"age\":121", "\"age\":30.5", "\"age\":\"30\"",
            "\"heightCm\":29", "\"heightCm\":251", "\"weightKg\":0", "\"weightKg\":351", "\"questions\":null",
            "\"questions\":[null]", "\"questions\":[1]", "\"questions\":[\" \"]",
            "\"questions\":[\"1\",\"2\",\"3\",\"4\",\"5\"]", "\"emergencyPhone\":100000000",
            "\"emergencyPhone\":\"1111111111\"", "\"emergencyPhone\":\"010-0000-0000\"", "\"role\":\"MANAGER\""})
    void rejectsMalformedDetailsBeforeAnyWrite(String replacement) throws Exception {
        var body = mapper.readValue(BODY, ObjectNode.class);
        ((ObjectNode) body.get("careDetails")).setAll(mapper.readValue("{" + replacement + "}", ObjectNode.class));
        mvc.perform(as(PATIENT, post(CREATE)).content(body.toString())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_appointment_request"));
        verifyNoInteractions(appointments, care);
    }

    @Test
    void listNormalDetailAndGuardianNeverReadExtraFields() throws Exception {
        when(appointments.getMyAppointments(PATIENT)).thenReturn(List.of(view));
        mvc.perform(as(PATIENT, get(LIST))).andExpect(status().isOk())
                .andExpect(jsonPath("$.appointments[0].careDetails").doesNotExist());
        mvc.perform(as(PATIENT, get(DETAIL))).andExpect(status().isOk()).andExpect(jsonPath("$.careDetails").doesNotExist());
        mvc.perform(as(GUARDIAN, get(READ))).andExpect(status().isOk()).andExpect(jsonPath("$.careDetails").doesNotExist());
        verify(care, never()).read(any(), any());
        mvc.perform(as(PATIENT, get(READ))).andExpect(status().isOk())
                .andExpect(jsonPath("$.careDetails.emergencyPhone").value("01000000000"));
    }

    @Test
    void onlyCurrentAssignedApprovedManagerSeesActiveSessionDetails() throws Exception {
        when(accounts.lookup(MANAGER.firebaseUid())).thenReturn(new FirebaseAccountStatus.Account(true, null));
        when(approval.approved(MANAGER.firebaseUid())).thenReturn(false, true);
        mvc.perform(as(MANAGER, get(READ))).andExpect(status().isOk()).andExpect(jsonPath("$.careDetails").doesNotExist());
        mvc.perform(as(MANAGER, get(READ))).andExpect(status().isOk()).andExpect(jsonPath("$.careDetails.sex").value("FEMALE"));
        when(view.status()).thenReturn("COMPLETED");
        mvc.perform(as(MANAGER, get(READ))).andExpect(status().isOk()).andExpect(jsonPath("$.careDetails").doesNotExist());
        when(view.status()).thenReturn("IN_PROGRESS");
        when(view.managerUserId()).thenReturn(UUID.randomUUID());
        mvc.perform(as(MANAGER, get(READ))).andExpect(status().isOk()).andExpect(jsonPath("$.careDetails").doesNotExist());
        verify(care).read(view, MANAGER.id());
    }

    private MockHttpServletRequestBuilder as(AppUser user, MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + user.firebaseUid())
                .header("X-Firebase-AppCheck", "app").contentType("application/json");
    }
}
