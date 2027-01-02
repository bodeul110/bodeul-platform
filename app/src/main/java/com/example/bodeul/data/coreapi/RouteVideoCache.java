package com.example.bodeul.data.coreapi;

import com.example.bodeul.data.guide.HospitalRouteVideoSource.Clip;
import com.example.bodeul.data.guide.HospitalRouteVideoSource.Segment;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** 단일 영상 작업 큐에서 호출한다. 캐시만으로는 재생을 허용하지 않는다. */
final class RouteVideoCache {
    static final int CHUNK = 1024 * 1024;
    static final int LIMIT = 192 * CHUNK;
    record Item(Segment segment, int size, String hash) {
        Item {
            if (segment == null || size <= 0 || size > LIMIT || hash == null || !hash.matches("[a-f0-9]{64}")) {
                throw new IllegalArgumentException("등록된 영상 정보가 올바르지 않습니다.");
            }
        }
    }
    interface Parts {
        byte[] read(int offset) throws Exception;
    }

    private final File directory;

    RouteVideoCache(File cacheDir) {
        this.directory = new File(cacheDir, "route-v1");
    }

    Clip load(String scope, Item item, BooleanSupplier active, Parts source, IntConsumer progress) throws Exception {
        check(active);
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException();
        String prefix = item.segment().name() + "-";
        String fingerprint = hex(MessageDigest.getInstance("SHA-256")
                .digest((scope + ":" + item.hash()).getBytes(StandardCharsets.UTF_8)));
        File file = new File(directory, prefix + fingerprint + ".mp4");
        File partial = new File(directory, prefix + fingerprint + ".part");
        File[] files = directory.listFiles();
        if (files == null) throw new IOException();
        for (File other : files) {
            if (other.getName().startsWith(prefix) && !file.equals(other) && !partial.equals(other)) remove(other);
        }
        if (file.exists()) {
            if (verified(file, item, active)) {
                // 이미 받은 영상도 서버의 현재 권한·버전·원본 내림 여부를 먼저 확인한다.
                checked(source, 0, item.size());
                check(active);
                progress.accept(100);
                return clip(item, file);
            }
            remove(file);
        }

        try (RandomAccessFile download = new RandomAccessFile(partial, "rw")) {
            // 앱 중단으로 잘린 조각은 다시 받는다. 마지막 조각도 서버의 재승인 대상이다.
            int offset = download.length() < item.size() ? (int) (download.length() / CHUNK) * CHUNK : 0;
            download.setLength(offset);
            download.seek(offset);
            while (offset < item.size()) {
                check(active);
                byte[] part = checked(source, offset, item.size());
                check(active);
                download.write(part);
                offset += part.length;
                progress.accept((int) (99L * offset / item.size()));
            }
        }
        if (!verified(partial, item, active)) {
            remove(partial);
            throw new IOException("받은 영상의 내용이 다릅니다.");
        }
        check(active);
        if (!partial.renameTo(file)) throw new IOException();
        progress.accept(100);
        return clip(item, file);
    }

    private static byte[] checked(Parts source, int offset, int size) throws Exception {
        byte[] part = source.read(offset);
        if (part == null || part.length != Math.min(size - offset, CHUNK)) throw new IOException();
        return part;
    }

    private static Clip clip(Item item, File file) {
        return new Clip(item.segment(), file, item.size(), file.lastModified(), Long.parseLong(item.hash().substring(0, 15), 16));
    }

    private static void check(BooleanSupplier active) throws InterruptedIOException {
        if (!active.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }

    private static void remove(File file) throws IOException {
        if (!file.delete() && file.exists()) throw new IOException();
    }

    private static boolean verified(File file, Item item, BooleanSupplier active) throws Exception {
        if (!file.isFile() || file.length() != item.size()) return false;
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        try (var input = new FileInputStream(file)) {
            byte[] bytes = new byte[65536];
            for (int n; (n = input.read(bytes)) != -1;) {
                check(active);
                hash.update(bytes, 0, n);
            }
        }
        return item.hash().equals(hex(hash.digest()));
    }

    private static String hex(byte[] bytes) {
        StringBuilder value = new StringBuilder();
        for (byte b : bytes) value.append(Character.forDigit((b & 255) >>> 4, 16)).append(Character.forDigit(b & 15, 16));
        return value.toString();
    }
}
