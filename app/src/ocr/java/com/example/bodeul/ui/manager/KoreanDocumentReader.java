package com.example.bodeul.ui.manager;

import android.graphics.Bitmap;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import java.util.function.Function;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions;

/** 인식 원문은 호출자에게 반환하지 않고 허용한 필드만 추려 전달한다. */
final class KoreanDocumentReader {
    private KoreanDocumentReader() {}

    static boolean available() { return true; }

    static <T> Task<T> read(Bitmap bitmap, Function<String, T> extract) {
        try {
            var recognizer = TextRecognition.getClient(new KoreanTextRecognizerOptions.Builder().build());
            try {
                return recognizer.process(InputImage.fromBitmap(bitmap, 0))
                        .addOnCompleteListener(done -> recognizer.close())
                        .continueWith(done -> done.isSuccessful() ? extract.apply(done.getResult().getText()) : null);
            } catch (RuntimeException error) {
                recognizer.close();
                throw error;
            }
        } catch (RuntimeException | LinkageError unavailable) {
            return Tasks.forResult(null);
        }
    }
}
