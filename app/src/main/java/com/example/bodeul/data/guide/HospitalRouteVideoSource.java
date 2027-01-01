package com.example.bodeul.data.guide;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.os.Build;

import androidx.annotation.Nullable;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.domain.model.GuideStep;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 별도 설치 또는 내부 통합 검수본만 읽는다. 서버 필드를 파일 경로로 사용하지 않는다. */
public final class HospitalRouteVideoSource {
    public enum Segment { CLINIC, ENTRANCE }

    public record Clip(Segment segment, File file, long size, long modified) {}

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
        long version = new File(context.getPackageCodePath()).lastModified();
        for (String name : new String[]{"clinic.mp4", "entrance.mp4"}) {
            File target = new File(dir, name);
            if (target.length() > 0 && target.lastModified() == version) continue;
            File tmp = new File(dir, name + ".partial");
            try {
                try (InputStream in = context.getAssets().open("route-review/" + name);
                     FileOutputStream out = new FileOutputStream(tmp)) {
                    byte[] buffer = new byte[65536];
                    for (int n; (n = in.read(buffer)) != -1;) out.write(buffer, 0, n);
                }
                if (!tmp.setLastModified(version) || !tmp.renameTo(target)) tmp.delete();
            } catch (IOException unavailable) {
                tmp.delete();
            }
        }
    }

    public static List<Clip> find(Context context, GuideStep step) {
        if (!BuildConfig.DEBUG || !isUnbound(step)) return Collections.emptyList();
        File directory = directory(context);
        List<Clip> clips = new ArrayList<>(2);
        addIfPresent(clips, Segment.CLINIC, new File(directory, "clinic.mp4"));
        addIfPresent(clips, Segment.ENTRANCE, new File(directory, "entrance.mp4"));
        if (BuildConfig.INTEGRATED_PREVIEW) {
            long version = new File(context.getPackageCodePath()).lastModified();
            clips.removeIf(clip -> clip.modified() != version);
        }
        return clips;
    }

    // V21에 이미 지정된 자산이나 불완전한 참조를 개발용 예시로 덮지 않는다.
    static boolean isUnbound(GuideStep step) {
        return step.getVideoAssetId().isEmpty() && step.getVideoAssetVersion().isEmpty()
                && step.getVideoFallbackText().isEmpty();
    }

    private static void addIfPresent(List<Clip> clips, Segment segment, File file) {
        if (file.isFile() && file.canRead() && file.length() > 0) {
            clips.add(new Clip(segment, file, file.length(), file.lastModified()));
        }
    }

    /** 미리보기는 원본에서 읽어 메모리에만 둔다. 호출자는 백그라운드에서 실행한다. */
    @Nullable
    public static Bitmap poster(Clip clip) {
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
