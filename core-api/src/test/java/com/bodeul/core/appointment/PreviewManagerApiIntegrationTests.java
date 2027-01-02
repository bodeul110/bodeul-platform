package com.bodeul.core.appointment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Base64;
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
import com.bodeul.core.consent.AdultPatientGuardianSharingPolicy.InformationScope;
import com.bodeul.core.consent.GuardianSharingConsentAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = {PreviewManagerController.class, ManagerMatchController.class},
        properties = {"bodeul.app-check.mode=observe", "bodeul.manager-matching.enabled=true",
                "bodeul.match-payment-preview.enabled=true", "bodeul.care-details-preview.enabled=true"})
@Import({SecurityConfig.class, ApiErrorWriter.class, ManagerMatchService.class, PreviewManagerService.class})
@ActiveProfiles({"database", "preview"})
class PreviewManagerApiIntegrationTests {
    private static final UUID ID = UUID.randomUUID();
    private static final String OWN = "/api/appointments/manager-matches/profile";
    private static final String FILTER = "/api/appointments/manager-matches/filtered";
    private static final String DETAIL = "/api/appointments/" + ID + "/manager-profile";
    private static final AppUser PATIENT = new AppUser(UUID.randomUUID(), "patient-test", AppUserRole.PATIENT);
    private static final AppUser GUARDIAN = new AppUser(UUID.randomUUID(), "guardian-test", AppUserRole.GUARDIAN);
    private static final AppUser MANAGER = new AppUser(UUID.randomUUID(), "manager-test", AppUserRole.MANAGER);
    private static final String EDIT = """
            {"introduction":" 함께 걷겠습니다. ","version":0}
            """;

    @Autowired MockMvc mvc;
    @MockitoBean FirebaseTokenVerifier auth;
    @MockitoBean AppCheckTokenVerifier check;
    @MockitoBean AppUserRepository users;
    @MockitoBean FirebaseAccountStatus accounts;
    @MockitoBean ManagerDocumentApproval approval;
    @MockitoBean ManagerMatchRepository matches;
    @MockitoBean PreviewManagerRepository profiles;
    @MockitoBean AppointmentRepository appointments;
    @MockitoBean GuardianSharingConsentAccess consents;

    @BeforeEach
    void setup() {
        when(check.verify("app")).thenReturn(new AppCheckTokenVerifier.VerifiedToken("test-app"));
        for (var user : List.of(PATIENT, GUARDIAN, MANAGER)) {
            when(auth.verify(user.firebaseUid())).thenReturn(new FirebaseTokenVerifier.VerifiedToken(user.firebaseUid()));
            when(users.findByFirebaseUid(user.firebaseUid())).thenReturn(Optional.of(user));
        }
        when(users.findById(MANAGER.id())).thenReturn(Optional.of(MANAGER));
        when(matches.previewAvailable()).thenReturn(true);
        when(profiles.available()).thenReturn(true);
        when(accounts.lookup(MANAGER.firebaseUid())).thenReturn(
                new FirebaseAccountStatus.Account(true, Instant.parse("2025-03-31T15:00:00Z")));
        when(approval.approved(MANAGER.firebaseUid())).thenReturn(true);
    }

    @Test
    void checkIsRequiredEvenInObservationMode() throws Exception {
        for (var path : List.of(OWN, FILTER, DETAIL)) {
            mvc.perform(get(path).header("Authorization", "Bearer " + MANAGER.firebaseUid()))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").value("missing_app_check"));
        }
        verifyNoInteractions(appointments, profiles, matches, accounts, approval);
    }

    @Test
    void onlyApprovedManagersCanReadAndWriteOwnProfile() throws Exception {
        mvc.perform(as(PATIENT, get(OWN))).andExpect(status().isForbidden());
        mvc.perform(as(GUARDIAN, post(OWN).content(EDIT))).andExpect(status().isForbidden());
        var row = new PreviewManagerRepository.Summary("보들", "함께 걷겠습니다.", 3, new BigDecimal("36.8"), 1L);
        when(profiles.write(MANAGER.id(), 0, row.introduction())).thenReturn(row);
        mvc.perform(as(MANAGER, post(OWN).content(EDIT))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                    {"displayName":"보들","joinedOn":"2025-04-01","introduction":"함께 걷겠습니다.",
                     "photoUrl":null,"badges":["병원 동행 매니저"],"completedCount":3,"temperature":36.8,"version":1}
                    """, JsonCompareMode.STRICT));
        when(approval.approved(MANAGER.firebaseUid())).thenReturn(false);
        mvc.perform(as(MANAGER, post(OWN).content(EDIT))).andExpect(status().isForbidden());
        mvc.perform(as(MANAGER, get(FILTER + "?sex=MALE"))).andExpect(status().isForbidden());
        verify(profiles, times(1)).write(any(), anyLong(), any());
        verify(matches, never()).filtered(any(), any(), any(), any());
    }

    @Test
    void portraitOnlyAcceptsCanonicalPixelsAndEmptyStringForRemoval() throws Exception {
        byte[] pixels = new byte[56 * 56 * 2];
        String encoded = Base64.getEncoder().encodeToString(pixels);
        String body = """
                {"introduction":"소개","version":0,"portrait":"%s"}
                """;
        for (var invalid : List.of("https://example.test/pic.jpg", "AA==", encoded.substring(0, 8363),
                encoded.substring(0, 8362) + "B=", "A".repeat(8364))) {
            mvc.perform(as(MANAGER, post(OWN).content(body.formatted(invalid)))).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(profiles, accounts);
        when(profiles.writePortrait(MANAGER.id(), 0, "소개", pixels)).thenReturn(
                new PreviewManagerRepository.Summary("보들", "소개", 1, new BigDecimal("36.5"), 1L, pixels));
        mvc.perform(as(MANAGER, post(OWN).content(body.formatted(encoded)))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.portrait").value(encoded))
                .andExpect(jsonPath("$.photoUrl").value(org.hamcrest.Matchers.nullValue()));
        when(profiles.writePortrait(MANAGER.id(), 0, "소개", new byte[0])).thenReturn(
                new PreviewManagerRepository.Summary("보들", "소개", 1, new BigDecimal("36.5"), 1L));
        mvc.perform(as(MANAGER, post(OWN).content(body.formatted("")))).andExpect(status().isOk())
                .andExpect(jsonPath("$.portrait").doesNotHaveJsonPath());
        when(approval.approved(MANAGER.firebaseUid())).thenReturn(false);
        mvc.perform(as(MANAGER, post(OWN).content(body.formatted(encoded)))).andExpect(status().isForbidden());
        verify(profiles, times(2)).writePortrait(any(), anyLong(), any(), any());
    }

    @Test
    void ownProfileKeepsUnknownDateNullAndReportsConcurrentEdit() throws Exception {
        when(accounts.lookup(MANAGER.firebaseUid())).thenReturn(new FirebaseAccountStatus.Account(true, null));
        when(profiles.read(MANAGER.id(), null, MANAGER.id())).thenReturn(
                new PreviewManagerRepository.Summary("", "", 0, new BigDecimal("36.5"), 1L));
        mvc.perform(as(MANAGER, get(OWN))).andExpect(status().isOk())
                .andExpect(jsonPath("$.joinedOn").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.version").value(1));
        when(profiles.write(MANAGER.id(), 0, "함께 걷겠습니다."))
                .thenThrow(AppointmentException.profileVersionConflict());
        mvc.perform(as(MANAGER, post(OWN).content(EDIT))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("manager_profile_version_conflict"));
    }

    @Test
    void stopsBeforeFirebaseIfPreviewOrMigrationIsMissing() throws Exception {
        when(matches.previewAvailable()).thenReturn(false, true);
        when(profiles.available()).thenReturn(false);
        mvc.perform(as(MANAGER, get(OWN))).andExpect(status().isServiceUnavailable());
        mvc.perform(as(MANAGER, get(FILTER + "?minAge=80"))).andExpect(status().isServiceUnavailable());
        verifyNoInteractions(accounts, approval);
    }

    @Test
    void guardianMustHaveCurrentAppointmentConsentAndAnActiveAssignedManager() throws Exception {
        var booking = mock(AppointmentRepository.AppointmentRecord.class);
        when(booking.guardianUserId()).thenReturn(GUARDIAN.id());
        when(booking.patientUserId()).thenReturn(PATIENT.id());
        when(booking.managerUserId()).thenReturn(MANAGER.id());
        when(booking.status()).thenReturn("IN_PROGRESS");
        when(appointments.findById(ID)).thenReturn(Optional.of(booking));
        mvc.perform(as(GUARDIAN, get(DETAIL))).andExpect(status().isForbidden());
        verifyNoInteractions(accounts, approval);
        when(consents.isAllowed(GUARDIAN, ID, PATIENT.id(), GUARDIAN.id(), InformationScope.APPOINTMENT))
                .thenReturn(true, false);
        when(profiles.read(GUARDIAN.id(), ID, MANAGER.id())).thenReturn(
                new PreviewManagerRepository.Summary("", "소개", null, new BigDecimal("36.5"), null, null,
                        java.util.List.of("DEMENTIA", "CARE", "OTHER", "CARE", "PRIVATE")));
        mvc.perform(as(GUARDIAN, get(DETAIL))).andExpect(status().isOk())
                .andExpect(content().json("""
                    {"displayName":"","joinedOn":"2025-04-01","introduction":"소개","photoUrl":null,
                     "badges":["병원 동행 매니저","요양보호사 자격증","간병사 자격증 (민간자격)","치매교육 수료증"],"completedCount":null,"temperature":36.5,"version":null}
                    """, JsonCompareMode.STRICT));
        mvc.perform(as(GUARDIAN, get(DETAIL))).andExpect(status().isForbidden());
        when(accounts.lookup(MANAGER.firebaseUid())).thenReturn(new FirebaseAccountStatus.Account(false, null));
        mvc.perform(as(PATIENT, get(DETAIL))).andExpect(status().isForbidden());
        when(booking.status()).thenReturn("CANCELED");
        mvc.perform(as(PATIENT, get(DETAIL))).andExpect(status().isForbidden());
        verify(profiles, times(1)).read(any(), any(), any());
    }

    @Test
    void filteredRequestReturnsTheSameMinimalOfferShape() throws Exception {
        when(matches.filtered(MANAGER.id(), "FEMALE", 40, 79)).thenReturn(
                List.of(new ManagerMatchService.Offer(ID, 7, "병원", "2030-05-05 12:00", null)));
        mvc.perform(as(MANAGER, get(FILTER + "?sex=FEMALE&minAge=40&maxAge=79")))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                    {"offers":[{"id":"%s","version":7,"hospitalName":"병원",
                    "appointmentAt":"2030-05-05 12:00","hospitalAppointmentAt":null}]}
                    """.formatted(ID), JsonCompareMode.STRICT));
        mvc.perform(as(MANAGER, get(FILTER + "?maxAge=9"))).andExpect(status().isOk());
        mvc.perform(as(MANAGER, get(FILTER + "?minAge=80"))).andExpect(status().isOk());
        verify(matches, never()).list(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "?age=54", "?sex=F", "?sex=MALE&sex=FEMALE", "?minAge=0", "?minAge=34",
            "?maxAge=89", "?maxAge=10", "?minAge=40&maxAge=39", "?sex=MALE&managerId=e"})
    void invalidAgeAndSexNeverFallBackToAllOffers(String query) throws Exception {
        mvc.perform(as(MANAGER, get(FILTER + query))).andExpect(status().isBadRequest());
        verifyNoInteractions(accounts, approval, matches);
    }

    @Test
    void rejectsClientComputedFieldsAndContactDetails() throws Exception {
        for (String body : List.of("{}", "{\"version\":-1,\"introduction\":\"\"}",
                "{\"version\":0,\"introduction\":\"\",\"temperature\":90}",
                "{\"version\":0,\"introduction\":\"" + "가".repeat(151) + "\"}",
                "{\"version\":0,\"introduction\":\"０１０-１２３４-５６７８\"}",
                "{\"version\":0,\"introduction\":\"a@example.test\"}",
                "{\"version\":0,\"introduction\":\"예약은 example.test/path 에서\"}",
                "{\"version\":0,\"introduction\":\"안내。한국\"}",
                "{\"version\":0,\"introduction\":\"https://example.test\"}")) {
            mvc.perform(as(MANAGER, post(OWN).content(body))).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(profiles, accounts);
    }

    private MockHttpServletRequestBuilder as(AppUser user, MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + user.firebaseUid())
                .header("X-Firebase-AppCheck", "app").contentType("application/json");
    }
}
