package com.bodeul.core.session;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Optional;
import java.util.regex.Pattern;

import com.google.cloud.storage.BlobId;
import com.google.cloud.storage.Storage;
import com.google.cloud.storage.StorageOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** 검수한 두 객체의 세대와 해시만 고정한다. 클라이언트는 버킷과 객체 경로를 지정할 수 없다. */
@Component
@Profile("preview & database & !production")
class PreviewRouteVideoStore {
    static final int CHUNK = 1024 * 1024;
    static final int MAX = 192 * CHUNK;
    private static final Pattern LABEL = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{0,79}");
    private static final Pattern PIN = Pattern.compile("[1-9][0-9]{0,18}:[1-9][0-9]{0,8}:[a-f0-9]{64}");
    private static final String PROJECT = "bodeul-dev";

    record Asset(String segment, int size, String sha256) {}
    record Pinned(Asset asset, long generation) {}
    record Pair(String id, String version, Pinned clinic, Pinned entrance) {
        Pinned find(String segment) {
            return switch (segment) {
                case "CLINIC" -> clinic;
                case "ENTRANCE" -> entrance;
                default -> throw CompanionSessionException.notFound();
            };
        }
    }

    private final Optional<Pair> pair;
    private volatile Storage storage;

    @Autowired
    PreviewRouteVideoStore(@Value("${FIREBASE_PROJECT_ID:}") String project,
            @Value("${BODEUL_PREVIEW_ROUTE_ID:}") String id,
            @Value("${BODEUL_PREVIEW_ROUTE_VERSION:}") String version,
            @Value("${BODEUL_PREVIEW_ROUTE_CLINIC:}") String clinic,
            @Value("${BODEUL_PREVIEW_ROUTE_ENTRANCE:}") String entrance) {
        this(project, id, version, clinic, entrance, null);
    }

    PreviewRouteVideoStore(String project, String id, String version, String clinic, String entrance, Storage storage) {
        this.storage = storage;
        pair = approved(project, id, version, clinic, entrance);
    }

    Optional<Pair> approved() { return pair; }

    private static Optional<Pair> approved(String project, String id, String version, String clinic, String entrance) {
        if (!PROJECT.equals(project) || !LABEL.matcher(id).matches() || !LABEL.matcher(version).matches()
                || !PIN.matcher(clinic).matches() || !PIN.matcher(entrance).matches()) return Optional.empty();
        try {
            Pinned first = pin("CLINIC", clinic);
            Pinned second = pin("ENTRANCE", entrance);
            if (first.asset().sha256().equals(second.asset().sha256())) return Optional.empty();
            return Optional.of(new Pair(id, version, first, second));
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }

    private static Pinned pin(String segment, String raw) {
        String[] fields = raw.split(":");
        int size = Integer.parseInt(fields[1]);
        if (size > MAX) throw new IllegalArgumentException("검수 영상 용량 초과");
        return new Pinned(new Asset(segment, size, fields[2]), Long.parseLong(fields[0]));
    }

    byte[] read(Pair approved, Pinned pin, int offset) {
        int size = pin.asset().size();
        if (offset < 0 || offset >= size || offset % CHUNK != 0) {
            throw CompanionSessionException.invalidRequest("영상 구간을 확인해 주세요.");
        }
        String path = "preview-routes/" + approved.id() + "/" + approved.version() + "/" + pin.asset().segment() + ".mp4";
        try {
            // 버전 보관이 켜져 있어도 교체·내림된 객체의 이전 세대는 읽지 않는다.
            BlobId object = BlobId.of(PROJECT + ".firebasestorage.app", path);
            Storage sdk = storage();
            var current = sdk.get(object);
            if (current == null || current.getGeneration() == null || current.getGeneration() != pin.generation()
                    || current.getSize() == null || current.getSize() != size
                    || !"video/mp4".equals(current.getContentType()) || current.getContentEncoding() != null) {
                throw new IOException();
            }
            ByteBuffer buffer = ByteBuffer.allocate(Math.min(CHUNK, size - offset));
            try (var channel = sdk.reader(object, Storage.BlobSourceOption.generationMatch(pin.generation()))) {
                channel.setChunkSize(CHUNK);
                channel.seek(offset);
                channel.limit((long) offset + buffer.capacity());
                while (buffer.hasRemaining()) {
                    if (channel.read(buffer) <= 0) throw new IOException();
                }
            }
            return buffer.array();
        } catch (IOException | RuntimeException unavailable) {
            throw CompanionSessionException.routeVideoUnavailable();
        }
    }

    private synchronized Storage storage() {
        if (storage == null) storage = StorageOptions.newBuilder().setProjectId(PROJECT).build().getService();
        return storage;
    }
}
