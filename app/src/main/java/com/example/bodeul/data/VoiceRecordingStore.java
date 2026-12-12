package com.example.bodeul.data;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** 업로드 대기 파일은 앱의 백업 제외 영역에 한 건만 두고 계정과 동행별로 분리한다. */
public final class VoiceRecordingStore {
    private static final long TTL = TimeUnit.HOURS.toMillis(24);
    private final File directory;
    private final String prefix;

    public VoiceRecordingStore(File root, String uid, UUID session) {
        directory = new File(root, "voice-preview");
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((uid + ":" + session).getBytes(StandardCharsets.UTF_8));
            StringBuilder key = new StringBuilder();
            for (byte b : digest) key.append(Integer.toHexString(256 + (b & 255)), 1, 3);
            prefix = key + "_";
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public static void cleanup(File root) {
        File[] files = new File(root, "voice-preview").listFiles();
        if (files == null) return;
        long now = System.currentTimeMillis();
        for (File file : files) {
            if (file.getName().endsWith(".part") || expired(file, now)) file.delete();
        }
    }

    private static boolean expired(File file, long now) {
        return now - file.lastModified() >= TTL || file.lastModified() > now;
    }

    public Pending pending() {
        File[] files = directory.listFiles();
        if (files == null) return null;
        for (File file : files) {
            String name = file.getName();
            if (!name.startsWith(prefix) || !name.endsWith(".m4a")) continue;
            if (expired(file, System.currentTimeMillis())) {
                file.delete();
                continue;
            }
            return new Pending(UUID.fromString(name.substring(prefix.length(), name.length() - 4)), file);
        }
        return null;
    }

    public File begin() throws IOException {
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException();
        if (pending() != null) throw new IOException();
        File partial = new File(directory, prefix + UUID.randomUUID() + ".part");
        if (!partial.createNewFile()) throw new IOException();
        return partial;
    }

    public Pending finish(File partial) throws IOException {
        String name = partial.getName();
        if (!directory.equals(partial.getParentFile()) || !name.startsWith(prefix)
                || !name.endsWith(".part") || partial.length() <= 0 || pending() != null) {
            throw new IOException();
        }
        UUID id = UUID.fromString(name.substring(prefix.length(), name.length() - 5));
        File target = new File(directory, prefix + id + ".m4a");
        if (!partial.renameTo(target)) throw new IOException();
        return new Pending(id, target);
    }

    public static final class Pending {
        public final UUID requestId;
        public final File audio;

        private Pending(UUID requestId, File audio) {
            this.requestId = requestId;
            this.audio = audio;
        }
    }
}
