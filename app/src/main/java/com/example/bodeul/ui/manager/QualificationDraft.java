package com.example.bodeul.ui.manager;

import android.app.Application;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.core.content.FileProvider;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;

import com.example.bodeul.data.SignupImageReader;
import com.example.bodeul.ui.manager.ManagerDocumentRegistrationViewModel.PendingDocumentSelection;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** 선택 결과는 회전까지만 보존한다. 화면 복원 번들에 원본 경로나 이미지를 넣지 않는다. */
public final class QualificationDraft extends AndroidViewModel {
    static final class Preview {
        final PendingDocumentSelection selection;
        final Uri uri;
        final Bitmap image;
        private final File capture;

        Preview(PendingDocumentSelection selection, Uri uri, Bitmap image, File capture) {
            this.selection = selection;
            this.uri = uri;
            this.image = image;
            this.capture = capture;
        }
    }

    private final ExecutorService reader = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final File directory;
    private final String authority;
    private File capture;
    private File uploading;
    private int generation;
    private boolean failed;
    final MutableLiveData<Preview> preview = new MutableLiveData<>();
    final MutableLiveData<Boolean> reading = new MutableLiveData<>(false);

    public QualificationDraft(Application app) {
        super(app);
        directory = new File(app.getCacheDir(), "qualification-capture");
        authority = app.getPackageName() + ".fileprovider";
        // 프로세스 강제 종료로 남은 카메라 임시 파일만 정리한다.
        reader.execute(() -> {
            File[] files = directory.listFiles();
            long deadline = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(1);
            if (files != null) for (File file : files) {
                if (file.getName().startsWith("proof-") && file.lastModified() < deadline) remove(file);
            }
        });
    }

    Uri prepareCamera() throws IOException {
        discardCapture();
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("촬영 공간 없음");
        capture = File.createTempFile("proof-", ".jpg", directory);
        return cameraUri();
    }

    Uri cameraUri() {
        return capture == null ? null : FileProvider.getUriForFile(getApplication(), authority, capture);
    }

    void discardCapture() {
        remove(capture);
        capture = null;
    }

    void read(PendingDocumentSelection selection, Uri uri) {
        int request = ++generation;
        File original = capture;
        capture = null;
        failed = false;
        reading.setValue(true);
        reader.execute(() -> {
            try {
                Bitmap image = SignupImageReader.read(getApplication().getContentResolver(), uri);
                main.post(() -> {
                    if (request != generation) {
                        remove(original);
                        return;
                    }
                    Preview old = preview.getValue();
                    if (old != null) remove(old.capture);
                    preview.setValue(new Preview(selection, uri, image, original));
                    reading.setValue(false);
                });
            } catch (IOException | RuntimeException error) {
                remove(original);
                main.post(() -> {
                    if (request != generation) return;
                    failed = true;
                    reading.setValue(false);
                });
            }
        });
    }

    boolean consumeFailure() {
        boolean value = failed;
        failed = false;
        return value;
    }

    void beginUpload(Preview item) {
        uploading = item.capture;
        preview.setValue(null);
    }

    void finishUpload() {
        remove(uploading);
        uploading = null;
    }

    void discard() {
        generation++;
        Preview current = preview.getValue();
        if (current != null) remove(current.capture);
        preview.setValue(null);
        reading.setValue(false);
        failed = false;
    }

    private static void remove(File file) {
        if (file != null) file.delete();
    }

    @Override protected void onCleared() {
        discard();
        discardCapture();
        finishUpload();
        reader.shutdown();
    }
}
