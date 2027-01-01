package com.example.bodeul.data.guide;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.os.Build;

import androidx.annotation.Nullable;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.domain.model.GuideStep;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** 별도 설치 또는 내부 통합 검수본만 읽는다. 서버 필드를 파일 경로로 사용하지 않는다. */
public final class HospitalRouteVideoSource {
    /** 검수 구간만 명시한다. 파일명·순서는 준비와 표시 경로에서 같은 목록을 사용한다. */
    public enum Segment {
        CLINIC("clinic.mp4"), ENTRANCE("entrance.mp4");

        private final String filename;
        Segment(String filename) { this.filename = filename; }
    }

    public record Clip(Segment segment, File file, long size, long modified, long checksum) {
        public boolean available() {
            return file.isFile() && file.canRead() && size > 0 && file.length() == size
                    && file.lastModified() == modified;
        }
    }

    private static volatile Map<Segment, Clip> bundled = Collections.emptyMap();

    private HospitalRouteVideoSource() {}

    private static File directory(Context context) {
        return BuildConfig.INTEGRATED_PREVIEW
                ? new File(context.getNoBackupFilesDir(), "route-bundled/v1")
                : new File(context.getNoBackupFilesDir(), "route-review/v1");
    }

    /** 재생기가 실제 파일을 요구하므로 검수본만 백업 제외 영역에 원자적으로 준비한다. */
    public static void prepareBundled(Context context) {
        if (!BuildConfig.DEBUG || !BuildConfig.INTEGRATED_PREVIEW) return;
        File dir = directory(context);
        if (!dir.mkdirs() && !dir.isDirectory()) return;
        Map<Segment, Clip> ready = new EnumMap<>(Segment.class);
        // APK의 자산과 크기·CRC가 같은 캐시만 노출한다. 파일 날짜만 같아도 손상됐을 수 있다.
        try (ZipFile apk = new ZipFile(context.getPackageCodePath())) {
            for (Segment segment : Segment.values()) {
                ZipEntry entry = apk.getEntry("assets/route-review/" + segment.filename);
                if (entry == null || entry.getSize() <= 0 || entry.getCrc() < 0) continue;
                File target = new File(dir, segment.filename);
                File tmp = new File(dir, segment.filename + ".partial");
                try {
                    if (!matches(target, entry)) {
                        try (InputStream in = apk.getInputStream(entry);
                             FileOutputStream out = new FileOutputStream(tmp)) {
                            if (copyAndCheck(in, out) != entry.getCrc()) continue;
                        }
                        if (tmp.length() != entry.getSize() || !tmp.renameTo(target)) continue;
                    }
                    ready.put(segment, new Clip(segment, target, entry.getSize(), target.lastModified(), entry.getCrc()));
                } catch (IOException unavailable) {
                    // 실패한 구간만 제외하고 나머지 영상 및 글 안내는 유지한다.
                } finally {
                    if (tmp.exists()) tmp.delete();
                }
            }
        } catch (IOException unavailable) {
            ready.clear();
        }
        bundled = Collections.unmodifiableMap(ready);
    }

    static boolean matches(File file, ZipEntry entry) throws IOException {
        if (!file.isFile() || file.length() != entry.getSize()) return false;
        try (InputStream in = new FileInputStream(file)) {
            return copyAndCheck(in, null) == entry.getCrc();
        }
    }

    private static long copyAndCheck(InputStream in, @Nullable FileOutputStream out) throws IOException {
        CRC32 crc = new CRC32();
        byte[] buffer = new byte[65536];
        for (int n; (n = in.read(buffer)) != -1;) {
            if (out != null) out.write(buffer, 0, n);
            crc.update(buffer, 0, n);
        }
        return crc.getValue();
    }

    public static List<Clip> find(Context context, GuideStep step) {
        if (!BuildConfig.DEBUG || !isUnbound(step)) return Collections.emptyList();
        File directory = directory(context);
        List<Clip> clips = new ArrayList<>();
        for (Segment segment : Segment.values()) {
            File file = new File(directory, segment.filename);
            Clip clip = BuildConfig.INTEGRATED_PREVIEW ? bundled.get(segment)
                    : new Clip(segment, file, file.length(), file.lastModified(), -1);
            if (clip != null && clip.available()) clips.add(clip);
        }
        return clips;
    }

    // V21에 이미 지정된 자산이나 불완전한 참조를 개발용 예시로 덮지 않는다.
    static boolean isUnbound(GuideStep step) {
        return step.getVideoAssetId().isEmpty() && step.getVideoAssetVersion().isEmpty()
                && step.getVideoFallbackText().isEmpty();
    }

    /** 미리보기는 원본에서 읽어 메모리에만 둔다. 호출자는 백그라운드에서 실행한다. */
    @Nullable
    public static Bitmap poster(Clip clip) {
        if (!clip.available()) return null;
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(clip.file().getAbsolutePath());
            int option = MediaMetadataRetriever.OPTION_CLOSEST_SYNC;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                return retriever.getScaledFrameAtTime(1_000_000L, option, 560, 996);
            }
            Bitmap frame = retriever.getFrameAtTime(1_000_000L, option);
            if (frame == null || frame.getWidth() <= 560) return frame;
            Bitmap scaled = Bitmap.createScaledBitmap(frame, 560,
                    Math.max(1, Math.round(frame.getHeight() * 560f / frame.getWidth())), true);
            frame.recycle();
            return scaled;
        } catch (RuntimeException unavailable) {
            return null;
        } finally {
            try {
                retriever.release();
            } catch (IOException | RuntimeException ignored) {
                // 일부 기기에서 손상된 파일의 디코더 정리도 실패한다.
            }
        }
    }
}
