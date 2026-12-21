package com.bodeul.core.voice;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.OptionalLong;
import java.util.concurrent.TimeUnit;

import com.google.cloud.storage.Blob;
import com.google.cloud.storage.BlobId;
import com.google.cloud.storage.BlobInfo;
import com.google.cloud.storage.HttpMethod;
import com.google.cloud.storage.Storage;
import com.google.cloud.storage.StorageException;
import com.google.cloud.storage.StorageOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("database")
class GcsVoiceRecordingStorage implements VoiceRecordingStorage {

    private final String projectId;
    private final String bucketName;
    private volatile Storage storage;

    @Autowired
    GcsVoiceRecordingStorage(
            @Value("${FIREBASE_PROJECT_ID:}") String projectId,
            VoiceAnalysisProperties properties) {
        this(projectId, properties.getRecordingBucket(), null);
    }

    GcsVoiceRecordingStorage(String projectId, String bucketName, Storage storage) {
        this.projectId = projectId == null ? "" : projectId.trim();
        this.bucketName = bucketName == null ? "" : bucketName.trim();
        this.storage = storage;
    }

    @Override
    public UploadTarget createUploadUrl(String storagePath, String contentType, long maxBytes, Duration ttl) {
        // 서명에 묶인 헤더다. 앱이 하나라도 다르게 보내면 저장소가 받지 않는다.
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", contentType);
        // 약속한 크기를 넘는 파일은 저장소가 거절한다.
        headers.put("x-goog-content-length-range", "1," + maxBytes);
        // 이미 올라온 녹음을 같은 주소로 바꿔치기하지 못한다.
        headers.put("x-goog-if-generation-match", "0");
        BlobInfo blobInfo = BlobInfo.newBuilder(BlobId.of(requireBucket(), storagePath)).build();
        try {
            URI url = requireStorage().signUrl(
                    blobInfo,
                    Math.max(1L, ttl.toSeconds()),
                    TimeUnit.SECONDS,
                    Storage.SignUrlOption.httpMethod(HttpMethod.PUT),
                    Storage.SignUrlOption.withExtHeaders(headers),
                    Storage.SignUrlOption.withV4Signature()).toURI();
            return new UploadTarget(url, Map.copyOf(headers));
        } catch (StorageException | IllegalStateException | IllegalArgumentException | URISyntaxException exception) {
            throw VoiceAnalysisException.storageUnavailable();
        }
    }

    @Override
    public OptionalLong findSize(String storagePath) {
        try {
            Blob blob = requireStorage().get(BlobId.of(requireBucket(), storagePath));
            return blob == null || blob.getSize() == null ? OptionalLong.empty() : OptionalLong.of(blob.getSize());
        } catch (StorageException exception) {
            throw VoiceAnalysisException.storageUnavailable();
        }
    }

    @Override
    public URI createDownloadUrl(String storagePath, Duration ttl) {
        BlobInfo blobInfo = BlobInfo.newBuilder(BlobId.of(requireBucket(), storagePath)).build();
        try {
            return requireStorage().signUrl(
                    blobInfo,
                    Math.max(1L, ttl.toSeconds()),
                    TimeUnit.SECONDS,
                    Storage.SignUrlOption.httpMethod(HttpMethod.GET),
                    Storage.SignUrlOption.withV4Signature()).toURI();
        } catch (StorageException | IllegalStateException | URISyntaxException exception) {
            // 서명 권한이 없거나 저장소에 닿지 못했다. SDK 예외를 밖으로 내보내지 않는다.
            throw VoiceAnalysisException.storageUnavailable();
        }
    }

    @Override
    public void delete(String storagePath) {
        try {
            requireStorage().delete(BlobId.of(requireBucket(), storagePath));
        } catch (StorageException exception) {
            throw VoiceAnalysisException.storageUnavailable();
        }
    }

    private String requireBucket() {
        if (bucketName.isEmpty()) {
            throw VoiceAnalysisException.storageUnavailable();
        }
        return bucketName;
    }

    private Storage requireStorage() {
        if (storage != null) {
            return storage;
        }
        if (projectId.isEmpty()) {
            throw VoiceAnalysisException.storageUnavailable();
        }
        synchronized (this) {
            if (storage == null) {
                try {
                    storage = StorageOptions.newBuilder()
                            .setProjectId(projectId)
                            .build()
                            .getService();
                } catch (RuntimeException exception) {
                    throw VoiceAnalysisException.storageUnavailable();
                }
            }
            return storage;
        }
    }
}
