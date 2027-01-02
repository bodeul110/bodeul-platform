package com.example.bodeul.data;

import android.content.Context;
import android.graphics.Bitmap;
import androidx.annotation.WorkerThread;
import com.example.bodeul.BuildConfig;
import java.io.File;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** 통합 개발 가입에서 동의한 샘플만 새 계정에 연결한다. 자동으로 제출하거나 공개하지 않는다. */
public final class ManagerSignupDrafts {
    public enum Kind {
        PORTRAIT, PROOF, CARE, PRIVATE, DEMENTIA;

        public static Kind optional(QualificationSamples.Kind kind) {
            return switch (kind) {
                case CARE -> CARE;
                case PRIVATE -> PRIVATE;
                case DEMENTIA -> DEMENTIA;
            };
        }
    }

    private static final String ALIAS = "bodeul-signup-preview-v1";
    private static final DevicePreviewStore STORE = new DevicePreviewStore(ALIAS, 768);
    private static final long LIFETIME = TimeUnit.HOURS.toMillis(24);

    private ManagerSignupDrafts() {}

    @WorkerThread
    public static boolean save(Context context, String uid, Bitmap portrait, Bitmap proof) {
        return save(context, uid, portrait, proof, java.util.Collections.emptyMap());
    }

    @WorkerThread
    public static boolean save(Context context, String uid, Bitmap portrait, Bitmap proof,
                               Map<QualificationSamples.Kind, Bitmap> optional) {
        if (!enabled() || portrait == null || proof == null) return false;
        synchronized (STORE) {
            try {
                STORE.save(context, uid, Kind.PORTRAIT.name(), resized(portrait, 192));
                STORE.save(context, uid, Kind.PROOF.name(), resized(proof, 768));
                for (var kind : QualificationSamples.Kind.values()) {
                    Bitmap image = optional.get(kind);
                    if (image == null) remove(context, uid, Kind.optional(kind));
                    else STORE.save(context, uid, Kind.optional(kind).name(), resized(image, QualificationSamples.MAX_EDGE));
                }
                return true;
            } catch (GeneralSecurityException | IOException | RuntimeException failure) {
                for (Kind kind : Kind.values()) remove(context, uid, kind);
                return false;
            }
        }
    }

    private static Bitmap resized(Bitmap source, int max) {
        int edge = Math.max(source.getWidth(), source.getHeight());
        if (edge <= max) return source;
        return Bitmap.createScaledBitmap(source, Math.max(1, source.getWidth() * max / edge),
                Math.max(1, source.getHeight() * max / edge), true);
    }

    public static boolean available(Context context, String uid, Kind kind) {
        if (!enabled()) return false;
        try {
            File file = STORE.file(context, uid, kind.name()).getBaseFile();
            return file.isFile() && !expired(file);
        } catch (GeneralSecurityException | RuntimeException error) {
            return false;
        }
    }

    @WorkerThread
    public static Bitmap read(Context context, String uid, Kind kind) throws IOException {
        synchronized (STORE) {
            if (!available(context, uid, kind)) throw new IOException("가입 미리보기를 찾을 수 없습니다.");
            try {
                Bitmap image = STORE.load(context, uid, kind.name());
                if (image == null) throw new IOException("가입 미리보기를 불러오지 못했습니다.");
                return image;
            } catch (GeneralSecurityException unavailable) {
                throw new IOException("가입 미리보기를 열 수 없습니다.");
            }
        }
    }

    @WorkerThread
    public static void remove(Context context, String uid, Kind kind) {
        if (!enabled()) return;
        synchronized (STORE) {
            try {
                STORE.file(context, uid, kind.name()).delete();
            } catch (GeneralSecurityException | RuntimeException failure) {
                // 잠금 해제 후 다음 앱 시작 시 만료 파일을 다시 정리한다.
            }
        }
    }

    @WorkerThread
    public static void cleanExpired(Context context) {
        if (!enabled()) return;
        synchronized (STORE) {
            File[] files = context.getNoBackupFilesDir().listFiles((dir, name) -> name.startsWith(ALIAS + "-"));
            if (files == null) return;
            for (File file : files) {
                if (file.isFile() && expired(file)) new android.util.AtomicFile(file).delete();
            }
        }
    }

    private static boolean expired(File file) {
        long age = System.currentTimeMillis() - file.lastModified();
        return age < 0 || age >= LIFETIME;
    }

    private static boolean enabled() {
        return BuildConfig.DEBUG && BuildConfig.INTEGRATED_PREVIEW;
    }
}
