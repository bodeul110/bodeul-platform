package com.example.bodeul.ui.manager;

import android.graphics.Bitmap;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import java.util.function.Function;

/** 운영·일반 개발 빌드는 사진 인식 모델을 포함하지 않는다. */
final class KoreanDocumentReader {
    private KoreanDocumentReader() {}

    static boolean available() { return false; }

    static boolean isPreparing(Exception error) { return false; }

    static void prepare(android.content.Context context) {}

    static <T> Task<T> read(Bitmap bitmap, Function<String, T> extract) {
        return Tasks.forResult(null);
    }
}
