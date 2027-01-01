package com.bodeul.core.session;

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
@ActiveProfiles({"local", "chat-activity-test"})
class ChatActivityApiTests {
    private static final String PATH = "/api/companion-sessions/chat-activity";

    @Autowired MockMvc mvc;
    @MockitoBean FirebaseTokenVerifier auth;
    @MockitoBean AppCheckTokenVerifier appCheck;
    @MockitoBean AppUserRepository users;
    @MockitoBean ChatActivityService activity;

    @Test
    void exactPathRequiresUserAndAppCheckAndReturnsOnlyTheActivityContract() throws Exception {
        var patient = new AppUserRepository.AppUser(UUID.randomUUID(), "patient", AppUserRole.PATIENT);
        when(auth.verify("valid")).thenReturn(new FirebaseTokenVerifier.VerifiedToken(patient.firebaseUid()));
        when(users.findByFirebaseUid(patient.firebaseUid())).thenReturn(Optional.of(patient));
        when(appCheck.verify("app")).thenReturn(new AppCheckTokenVerifier.VerifiedToken("test-app"));
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).header("Authorization", "Bearer valid"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").value("missing_app_check"));
        verifyNoInteractions(activity);
        UUID booking = UUID.randomUUID();
        when(activity.list(patient, false)).thenReturn(List.of(new ChatActivityService.Item(
                booking.toString(), 2000L, true, null, null)));
        mvc.perform(get(PATH).header("Authorization", "Bearer valid").header("X-Firebase-AppCheck", "app"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {"rooms":[{"appointmentId":"%s","lastMessageAtMillis":2000,"unread":true}]}
                        """.formatted(booking), JsonCompareMode.STRICT));
        when(activity.list(patient, true)).thenReturn(List.of(new ChatActivityService.Item(
                booking.toString(), 2000L, true, 2, "합성 메시지")));
        mvc.perform(get(PATH).param("includePreview", "true").header("Authorization", "Bearer valid")
                        .header("X-Firebase-AppCheck", "app"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {"rooms":[{"appointmentId":"%s","lastMessageAtMillis":2000,"unread":true,
                                   "unreadCount":2,"preview":"합성 메시지"}]}
                        """.formatted(booking), JsonCompareMode.STRICT));
        var pixels = new byte[6272];
        when(activity.withPortraits(patient)).thenReturn(List.of(new ChatActivityService.Item(
                booking.toString(), 2000L, true, 2, "합성 메시지", pixels)));
        mvc.perform(get(PATH).param("includePortrait", "true").header("Authorization", "Bearer valid")
                        .header("X-Firebase-AppCheck", "app"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rooms[0].portrait").doesNotHaveJsonPath());
        mvc.perform(get(PATH).param("includePreview", "true").param("includePortrait", "true")
                        .header("Authorization", "Bearer valid").header("X-Firebase-AppCheck", "app"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.rooms[0].portrait").value(java.util.Base64.getEncoder().encodeToString(pixels)));
    }
}
