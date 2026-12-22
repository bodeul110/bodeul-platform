package com.bodeul.core.appointment;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.bodeul.core.auth.AppCheckTokenVerifier;
import com.bodeul.core.auth.AppUserRepository;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.auth.FirebaseTokenVerifier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "bodeul.app-check.mode=observe")
@AutoConfigureMockMvc
@ActiveProfiles({"local", "notification-test", "appointment-test"})
class AppointmentNotificationApiTests {
    private static final String PATH = "/api/appointments/notifications";

    @Autowired MockMvc mvc;
    @MockitoBean FirebaseTokenVerifier auth;
    @MockitoBean AppCheckTokenVerifier appCheck;
    @MockitoBean AppUserRepository users;
    @MockitoBean AppointmentService appointments;
    @MockitoBean AppointmentPaymentService payments;
    @MockitoBean AppointmentNotificationService inbox;

    @Test
    void exactPathRequiresUserAndAppCheckAndReturnsOnlyTheNotificationContract() throws Exception {
        var patient = new AppUserRepository.AppUser(UUID.randomUUID(), "patient", AppUserRole.PATIENT);
        when(auth.verify("valid")).thenReturn(new FirebaseTokenVerifier.VerifiedToken(patient.firebaseUid()));
        when(users.findByFirebaseUid(patient.firebaseUid())).thenReturn(Optional.of(patient));
        when(appCheck.verify("app")).thenReturn(new AppCheckTokenVerifier.VerifiedToken("test-app"));
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).header("Authorization", "Bearer valid"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").value("missing_app_check"));
        verifyNoInteractions(inbox);
        UUID booking = UUID.randomUUID();
        when(inbox.list(patient)).thenReturn(List.of(new AppointmentNotificationService.Notice(
                booking, AppointmentNotificationService.Kind.COMPLETED, 1000L, 2000L, null)));
        mvc.perform(get(PATH).header("Authorization", "Bearer valid").header("X-Firebase-AppCheck", "app"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {"notifications":[{"appointmentId":"%s","kind":"COMPLETED",
                        "appointmentAtMillis":1000,"occurredAtMillis":2000}]}
                        """.formatted(booking), JsonCompareMode.STRICT));
        verifyNoInteractions(appointments, payments);
    }
}
