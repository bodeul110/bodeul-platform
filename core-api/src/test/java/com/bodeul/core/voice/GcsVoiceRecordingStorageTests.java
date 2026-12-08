package com.bodeul.core.voice;

import java.net.URI;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.util.OptionalLong;

import com.google.auth.oauth2.ServiceAccountCredentials;
import com.google.cloud.storage.Blob;
import com.google.cloud.storage.BlobId;
import com.google.cloud.storage.Storage;
import com.google.cloud.storage.StorageException;
import com.google.cloud.storage.StorageOptions;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GcsVoiceRecordingStorageTests {

    private static final String PATH = "voice-report-drafts/session/recording.m4a";

    private final Storage storage = mock(Storage.class);

    @Test
    void uploadAddressIsSignedForOnePutWithTheDeclaredFormatAndSizeLimit() throws Exception {
        GcsVoiceRecordingStorage recordingStorage =
                new GcsVoiceRecordingStorage("project", "recordings-seoul", signingStorage());

        VoiceRecordingStorage.UploadTarget target = recordingStorage.createUploadUrl(
                PATH, "audio/mp4", 209_715_200L, Duration.ofMinutes(15));

        URI url = target.url();
        assertThat(url.getScheme()).isEqualTo("https");
        assertThat(url.getHost()).isEqualTo("storage.googleapis.com");
        assertThat(url.getPath()).isEqualTo("/recordings-seoul/" + PATH);
        assertThat(url.getRawQuery())
                .contains("X-Goog-Algorithm=GOOG4-RSA-SHA256", "X-Goog-Expires=900", "X-Goog-Signature=")
                // 형식, 크기 한도, 덮어쓰기 금지가 서명에 묶여 있어야 한다. 빠지면 앱이 아무 파일이나 올릴 수 있다.
                .contains("X-Goog-SignedHeaders=content-type%3Bhost"
                        + "%3Bx-goog-content-length-range%3Bx-goog-if-generation-match");
        assertThat(target.headers())
                .containsEntry("Content-Type", "audio/mp4")
                .containsEntry("x-goog-content-length-range", "1,209715200")
                .containsEntry("x-goog-if-generation-match", "0")
                .hasSize(3);
    }

    @Test
    void downloadAddressIsSignedForAShortGet() throws Exception {
        GcsVoiceRecordingStorage recordingStorage =
                new GcsVoiceRecordingStorage("project", "recordings-seoul", signingStorage());

        URI url = recordingStorage.createDownloadUrl(PATH, Duration.ofMinutes(10));

        assertThat(url.getScheme()).isEqualTo("https");
        assertThat(url.getHost()).isEqualTo("storage.googleapis.com");
        assertThat(url.getPath()).isEqualTo("/recordings-seoul/" + PATH);
        assertThat(url.getRawQuery())
                .contains("X-Goog-Algorithm=GOOG4-RSA-SHA256", "X-Goog-Expires=600",
                        "X-Goog-SignedHeaders=host", "X-Goog-Signature=");
    }

    @Test
    void missingBucketOrCredentialsThatCannotSignAreReportedAsUnavailable() {
        GcsVoiceRecordingStorage unconfigured = new GcsVoiceRecordingStorage("project", " ", storage);
        assertThatThrownBy(() -> unconfigured.createDownloadUrl(PATH, Duration.ofMinutes(10)))
                .extracting(exception -> ((VoiceAnalysisException) exception).error())
                .isEqualTo("voice_recording_storage_unavailable");
        assertThatThrownBy(() -> unconfigured.createUploadUrl(PATH, "audio/mp4", 10L, Duration.ofMinutes(10)))
                .extracting(exception -> ((VoiceAnalysisException) exception).error())
                .isEqualTo("voice_recording_storage_unavailable");
        verifyNoInteractions(storage);

        // 자격 증명 없이 만든 클라이언트는 서명할 수 없다.
        Storage unsigned = StorageOptions.newBuilder()
                .setProjectId("project")
                .setCredentials(com.google.cloud.NoCredentials.getInstance())
                .build()
                .getService();
        GcsVoiceRecordingStorage configured = new GcsVoiceRecordingStorage("project", "recordings-seoul", unsigned);
        assertThatThrownBy(() -> configured.createDownloadUrl(PATH, Duration.ofMinutes(10)))
                .extracting(exception -> ((VoiceAnalysisException) exception).error())
                .isEqualTo("voice_recording_storage_unavailable");
        assertThatThrownBy(() -> configured.createUploadUrl(PATH, "audio/mp4", 10L, Duration.ofMinutes(10)))
                .extracting(exception -> ((VoiceAnalysisException) exception).error())
                .isEqualTo("voice_recording_storage_unavailable");
    }

    @Test
    void sizeIsReadFromTheStoredRecordingAndMissingMeansNotUploaded() {
        GcsVoiceRecordingStorage recordingStorage =
                new GcsVoiceRecordingStorage("project", "recordings-seoul", storage);
        assertThat(recordingStorage.findSize(PATH)).isEmpty();

        Blob blob = mock(Blob.class);
        when(blob.getSize()).thenReturn(2_048L);
        when(storage.get(BlobId.of("recordings-seoul", PATH))).thenReturn(blob);
        assertThat(recordingStorage.findSize(PATH)).isEqualTo(OptionalLong.of(2_048L));

        when(storage.get(any(BlobId.class))).thenThrow(new StorageException(503, "unavailable"));
        assertThatThrownBy(() -> recordingStorage.findSize(PATH))
                .extracting(exception -> ((VoiceAnalysisException) exception).error())
                .isEqualTo("voice_recording_storage_unavailable");
    }

    @Test
    void deleteRemovesTheRecordingAndHidesStorageErrors() {
        GcsVoiceRecordingStorage recordingStorage =
                new GcsVoiceRecordingStorage("project", "recordings-seoul", storage);

        recordingStorage.delete(PATH);
        verify(storage).delete(BlobId.of("recordings-seoul", PATH));

        when(storage.delete(any(BlobId.class))).thenThrow(new StorageException(503, "unavailable"));
        assertThatThrownBy(() -> recordingStorage.delete(PATH))
                .extracting(exception -> ((VoiceAnalysisException) exception).error())
                .isEqualTo("voice_recording_storage_unavailable");
    }

    /** 테스트 안에서 만든 열쇠로 진짜 서명을 한다. 네트워크를 쓰지 않는다. */
    private static Storage signingStorage() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        ServiceAccountCredentials credentials = ServiceAccountCredentials.newBuilder()
                .setClientEmail("signer@project.iam.gserviceaccount.com")
                .setClientId("test-client")
                .setPrivateKey(generator.generateKeyPair().getPrivate())
                .setPrivateKeyId("test-key")
                .build();
        return StorageOptions.newBuilder()
                .setProjectId("project")
                .setCredentials(credentials)
                .build()
                .getService();
    }
}
