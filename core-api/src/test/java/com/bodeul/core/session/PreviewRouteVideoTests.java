package com.bodeul.core.session;

import java.nio.ByteBuffer;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import com.google.cloud.ReadChannel;
import com.google.cloud.storage.Blob;
import com.google.cloud.storage.BlobId;
import com.google.cloud.storage.Storage;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import static com.bodeul.core.session.PreviewRouteVideoStore.CHUNK;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PreviewRouteVideoTests {
    private final Storage storage = mock(Storage.class);
    private final PreviewRouteVideoAccess access = mock(PreviewRouteVideoAccess.class);
    private final UUID session = UUID.randomUUID();
    private final AppUser manager = new AppUser(UUID.randomUUID(), "manager", AppUserRole.MANAGER);
    private final String digest = "a".repeat(64);
    private final String tag = "\"" + digest + "\"";
    private final String first = "18:" + (CHUNK + 3) + ":" + digest;
    private final String second = "19:2000:" + "b".repeat(64);
    private final PreviewRouteVideoStore store =
            new PreviewRouteVideoStore("bodeul-dev", "sample", "v1", first, second, storage);
    private final PreviewRouteVideoController api = new PreviewRouteVideoController(access, store);
    private final BlobId object = BlobId.of("bodeul-dev.firebasestorage.app", "preview-routes/sample/v1/CLINIC.mp4");

    @Test
    void requiresApprovedPairInDevelopment() {
        assertThat(new PreviewRouteVideoStore("other", "sample", "v1", first, second).approved()).isEmpty();
        assertThat(new PreviewRouteVideoStore("bodeul-dev", "../x", "v1", first, second).approved()).isEmpty();
        for (String bad : new String[] {"", first, "0:4:" + digest, "9999999999999999999:4:" + digest,
                "11:201326593:" + "b".repeat(64), "2:9:abc"}) {
            assertThat(new PreviewRouteVideoStore("bodeul-dev", "sample", "v1", first, bad).approved()).isEmpty();
        }
        assertThatThrownBy(() -> api.manifest(manager, session)).isInstanceOf(CompanionSessionException.class);
        verifyNoInteractions(storage);
    }

    @Test
    void checksVersionAndOffsetBeforeCallingStorage() {
        when(access.permits(manager, session, "sample", "v1")).thenReturn(true);
        var manifest = api.manifest(manager, session);
        assertThat(manifest.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(manifest.getBody().segments()).extracting(PreviewRouteVideoStore.Asset::segment)
                .containsExactly("CLINIC", "ENTRANCE");
        assertThatThrownBy(() -> api.part(manager, session, "CLINIC", "*", 0))
                .isInstanceOf(CompanionSessionException.class);
        assertThatThrownBy(() -> api.part(manager, session, "else", tag, 0))
                .isInstanceOf(CompanionSessionException.class);
        for (int offset : new int[] {-CHUNK, 1, CHUNK + 3, 2 * CHUNK}) {
            assertThatThrownBy(() -> api.part(manager, session, "CLINIC", tag, offset))
                    .isInstanceOf(CompanionSessionException.class);
        }
        verifyNoInteractions(storage);
    }

    @Test
    void androidRequestsReceiveBoundedOctetsAndNonCacheableErrors() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(api)
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(new CompanionSessionErrorHandler()).build();
        String root = "/api/companion-sessions/" + session + "/route-video";
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new TestingAuthenticationToken(manager, null, "ROLE_MANAGER"));
        SecurityContextHolder.setContext(context);
        try {
            mvc.perform(get(root)).andExpect(status().isForbidden())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.error").value("companion_session_permission_denied"));
            when(access.permits(manager, session, "sample", "v1")).thenReturn(true);
            mvc.perform(get(root)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.segments[0].sha256").value(digest))
                    .andExpect(jsonPath("$.segments[0].generation").doesNotExist());
            String part = root + "/CLINIC?offset=" + CHUNK;
            mvc.perform(get(part).accept("application/octet-stream")).andExpect(status().isConflict())
                    .andExpect(content().contentType("application/json"))
                    .andExpect(header().string("Cache-Control", "no-store"));
            mvc.perform(get(part).accept("application/octet-stream").header("If-Match", tag))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.error").value("route_video_unavailable"));

            var blob = mock(Blob.class);
            when(storage.get(object)).thenReturn(blob);
            when(blob.getSize()).thenReturn((long) CHUNK + 3);
            when(blob.getGeneration()).thenReturn(18L);
            when(blob.getContentType()).thenReturn("video/mp4");
            ReadChannel stream = mock(ReadChannel.class);
            when(storage.reader(eq(object), any(Storage.BlobSourceOption.class))).thenReturn(stream);
            byte[] expected = {4, 5, 6};
            when(stream.read(any())).thenAnswer(invocation -> {
                invocation.<ByteBuffer>getArgument(0).put(expected);
                return expected.length;
            });
            mvc.perform(get(part).accept("application/octet-stream").header("If-Match", tag))
                    .andExpect(status().isOk()).andExpect(header().string("ETag", tag))
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(content().contentType("application/octet-stream"))
                    .andExpect(content().bytes(expected));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void checksGenerationAndDeliveryRightsAgainAtTheEnd() throws Exception {
        var blob = mock(Blob.class);
        when(storage.get(object)).thenReturn(blob);
        when(blob.getSize()).thenReturn((long) CHUNK + 3);
        when(blob.getGeneration()).thenReturn(19L);
        when(blob.getContentType()).thenReturn("video/mp4");
        when(access.permits(manager, session, "sample", "v1")).thenReturn(true);
        assertThatThrownBy(() -> api.part(manager, session, "CLINIC", tag, CHUNK))
                .isInstanceOf(CompanionSessionException.class);
        verify(storage, never()).reader(any(BlobId.class), any(Storage.BlobSourceOption.class));
        when(blob.getGeneration()).thenReturn(18L);
        ReadChannel stream = mock(ReadChannel.class);
        when(storage.reader(eq(object), any(Storage.BlobSourceOption.class))).thenReturn(stream);
        when(stream.read(any())).thenAnswer(invocation -> {
            ByteBuffer bytes = invocation.getArgument(0);
            bytes.put(new byte[] {4, 5, 6});
            return 3;
        });
        var response = api.part(manager, session, "CLINIC", tag, CHUNK);
        assertThat(response.getBody()).containsExactly(4, 5, 6);
        assertThat(response.getHeaders().getETag()).isEqualTo(tag);
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        verify(stream).seek(CHUNK);
        verify(stream).limit(CHUNK + 3);
        verify(stream).close();
        when(access.permits(manager, session, "sample", "v1")).thenReturn(true, false);
        assertThatThrownBy(() -> api.part(manager, session, "CLINIC", tag, CHUNK))
                .isInstanceOf(CompanionSessionException.class);
    }
}
