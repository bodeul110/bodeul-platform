package com.bodeul.core.session;

import java.util.List;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.mock.web.MockPart;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = CompanionSessionArtifactController.class, properties = "bodeul.app-check.mode=observe")
@ActiveProfiles({"preview", "database"})
@Import({SecurityConfig.class, ApiErrorWriter.class})
class CompanionSessionArtifactApiTests {
    private final UUID session = UUID.randomUUID();
    private final AppUserRepository.AppUser manager = new AppUserRepository.AppUser(
            UUID.randomUUID(), "manager", AppUserRole.MANAGER);
    @Autowired MockMvc mvc;
    @MockitoBean FirebaseTokenVerifier auth;
    @MockitoBean AppCheckTokenVerifier appCheck;
    @MockitoBean AppUserRepository users;
    @MockitoBean CompanionSessionArtifactService service;

    @BeforeEach
    void signIn() {
        when(auth.verify("user")).thenReturn(new FirebaseTokenVerifier.VerifiedToken(manager.firebaseUid()));
        when(users.findByFirebaseUid(manager.firebaseUid())).thenReturn(Optional.of(manager));
        when(appCheck.verify("app")).thenReturn(new AppCheckTokenVerifier.VerifiedToken("test-app"));
    }

    @ParameterizedTest
    @CsvSource({"PAYMENT_EVIDENCE,1", "PRESCRIPTION_IMAGE,2"})
    void acceptsAndroidTextFieldsAndRepeatedFiles(String purpose, int count) throws Exception {
        UUID requestId = UUID.randomUUID();
        var request = form(purpose, count).part(new MockPart("clientRequestId", requestId.toString().getBytes(UTF_8)));
        when(service.replace(eq(manager), eq(session), eq(purpose), eq(requestId), anyList()))
                .thenReturn(new CompanionSessionArtifactService.ArtifactListView(List.of()));
        mvc.perform(request.header("Authorization", "Bearer user"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"));
        verify(service).replace(eq(manager), eq(session), eq(purpose), eq(requestId),
                argThat(files -> files.size() == count && files.stream().noneMatch(f -> f.isEmpty())));
    }

    private MockHttpServletRequestBuilder download(UUID id) {
        return get("/api/companion-sessions/{session}/artifacts/{id}", session, id)
                .header("Authorization", "Bearer user")
                .header("X-Firebase-AppCheck", "app")
                .accept(MediaType.IMAGE_JPEG, MediaType.IMAGE_PNG, MediaType.APPLICATION_PDF);
    }

    @Test
    void successfulDownloadKeepsOriginalBytesAndType() throws Exception {
        UUID id = UUID.randomUUID();
        byte[] bytes = {1, 2, 3};
        when(service.download(manager, session, id)).thenReturn(
                new CompanionSessionArtifactService.DownloadedArtifact("image.jpg", "image/jpeg", bytes));
        mvc.perform(download(id))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_JPEG))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().bytes(bytes));
    }

    @Test
    void deniedDownloadPreservesForbiddenStatus() throws Exception {
        UUID id = UUID.randomUUID();
        when(service.download(manager, session, id)).thenThrow(CompanionSessionException.permissionDenied());
        mvc.perform(download(id))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.error").value("companion_session_permission_denied"));
    }

    @Test
    void missingFileReturnsJsonEvenWhenAndroidRequestsOnlyBinaryFormats() throws Exception {
        UUID id = UUID.randomUUID();
        when(service.download(manager, session, id)).thenThrow(CompanionSessionException.artifactNotFound());
        mvc.perform(download(id))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.error").value("companion_session_artifact_not_found"));
    }

    @Test
    void missingOrMalformedRequestIdDoesNotReachStorage() throws Exception {
        for (String id : new String[]{null, "invalid-id"}) {
            var request = form("PAYMENT_EVIDENCE", 1);
            if (id != null) request.part(new MockPart("clientRequestId", id.getBytes(UTF_8)));
            mvc.perform(request.header("Authorization", "Bearer user"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("invalid_companion_session_request"));
        }
        verifyNoInteractions(service);
    }

    @Test
    void validPartsDoNotReplaceAuthentication() throws Exception {
        mvc.perform(form("PAYMENT_EVIDENCE", 1)
                        .part(new MockPart("clientRequestId", UUID.randomUUID().toString().getBytes(UTF_8))))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    private MockMultipartHttpServletRequestBuilder form(String purpose, int count) {
        // Android는 일반 필드에 별도의 Content-Type을 지정하지 않는다.
        var request = multipart(HttpMethod.PUT, "/api/companion-sessions/{id}/artifacts", session)
                .part(new MockPart("purpose", purpose.getBytes(UTF_8)));
        request.header("X-Firebase-AppCheck", "app");
        for (int i = 0; i < count; i++) {
            request.file(new MockMultipartFile(
                    "attachments", "qa-" + i + ".jpg", "image/jpeg", new byte[]{1, 2, 3}));
        }
        return request;
    }
}
