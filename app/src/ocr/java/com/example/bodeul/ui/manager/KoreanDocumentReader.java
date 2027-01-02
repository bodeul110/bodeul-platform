package com.example.bodeul.ui.manager;

import android.content.Context;
import android.graphics.Bitmap;
import com.google.android.gms.common.moduleinstall.ModuleInstall;
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions;
import java.util.function.Function;

/** 인식 원문은 호출자에게 반환하지 않고 허용한 필드만 추려 전달한다. */
final class KoreanDocumentReader {
    private KoreanDocumentReader() {}

    static boolean available() { return true; }

    static boolean isPreparing(Exception error) {
        return error instanceof com.google.mlkit.common.MlKitException cause
                && cause.getErrorCode() == com.google.mlkit.common.MlKitException.UNAVAILABLE;
    }

    // 직접 설치한 검수본도 첫 촬영 전에 모듈을 준비한다. 설치가 늦어져도 직접 입력은 가능하다.
    static void prepare(Context context) {
        try {
            var reader = TextRecognition.getClient(new KoreanTextRecognizerOptions.Builder().build());
            try {
                ModuleInstall.getClient(context.getApplicationContext()).installModules(
                        ModuleInstallRequest.newBuilder().addApi(reader)
                                .addApi(GmsBarcodeScanning.getClient(context.getApplicationContext())).build());
            } finally {
                reader.close();
            }
        } catch (RuntimeException | LinkageError unavailable) {
            // 모듈 준비 여부는 실제로 사진을 읽을 때 다시 확인한다.
        }
    }

    static <T> Task<T> read(Bitmap bitmap, Function<String, T> extract) {
        try {
            var recognizer = TextRecognition.getClient(new KoreanTextRecognizerOptions.Builder().build());
            Bitmap input = bitmap;
            try {
                // 작은 이미지의 가는 획을 보존한다. 인식 뒤 영문 O와 숫자 0 등을 임의로 바꾸지 않는다.
                int width = bitmap.getWidth();
                int height = bitmap.getHeight();
                int edge = Math.max(width, height);
                if (edge < 1500 && Math.min(width, height) >= 32) {
                    int target = Math.min(1500, edge * 2);
                    input = Bitmap.createScaledBitmap(bitmap, width * target / edge, height * target / edge, true);
                }
                Bitmap prepared = input;
                return recognizer.process(InputImage.fromBitmap(prepared, 0))
                        .addOnCompleteListener(done -> {
                            recognizer.close();
                            if (prepared != bitmap) prepared.recycle();
                        })
                        .onSuccessTask(result -> Tasks.forResult(extract.apply(result.getText())));
            } catch (RuntimeException | LinkageError error) {
                recognizer.close();
                if (input != bitmap) input.recycle();
                throw error;
            }
        } catch (RuntimeException | LinkageError unavailable) {
            return Tasks.forException(new IllegalStateException("한글 인식기를 준비하지 못했습니다."));
        }
    }
}
