package com.example.bodeul.ui.manager;

import android.app.Application;
import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.core.content.FileProvider;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;

import com.example.bodeul.data.ManagerDocumentUploadPolicy;
import com.example.bodeul.data.ManagerSignupDrafts;
import com.example.bodeul.data.SignupImageReader;
import com.example.bodeul.ui.manager.ManagerDocumentRegistrationViewModel.PendingDocumentSelection;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** 선택 결과는 회전까지만 보존한다. 화면 복원 번들에 원본 경로나 이미지를 넣지 않는다. */
public final class QualificationDraft extends AndroidViewModel {
    static final class Preview {
        final PendingDocumentSelection selection;
        final Uri uri;
        final Bitmap image;
        private final File snapshot;
        final boolean signup;

        Preview(PendingDocumentSelection selection, Uri uri, Bitmap image, File snapshot, boolean signup) {
            this.signup = signup;
            this.selection = selection;
            this.uri = uri;
            this.image = image;
            this.snapshot = snapshot;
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
        // 프로세스 강제 종료로 남은 촬영·미리보기 임시 파일만 정리한다.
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

    void readSignup(PendingDocumentSelection selection) {
        start(selection, null);
    }

    void read(PendingDocumentSelection selection, Uri uri) {
        if (uri != null) start(selection, uri);
    }

    private void start(PendingDocumentSelection selection, Uri uri) {
        int request = ++generation;
        File original = capture;
        capture = null;
        failed = false;
        reading.setValue(true);
        reader.execute(() -> {
            try {
                Preview next = uri == null ? fromSignup(selection) : preparePreview(selection, uri);
                remove(original);
                main.post(() -> {
                    if (request != generation) {
                        remove(next.snapshot);
                        return;
                    }
                    Preview old = preview.getValue();
                    if (old != null) remove(old.snapshot);
                    preview.setValue(next);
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

    private Preview fromSignup(PendingDocumentSelection selection) throws IOException {
        Bitmap image = ManagerSignupDrafts.read(getApplication(), selection.getManagerUserId(), ManagerSignupDrafts.Kind.PROOF);
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("서류 저장 공간 없음");
        File snapshot = File.createTempFile("proof-", ".png", directory);
        try {
            try (FileOutputStream out = new FileOutputStream(snapshot)) {
                if (!image.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new IOException("서류 변환 실패");
            }
            Uri uri = FileProvider.getUriForFile(getApplication(), authority, snapshot);
            return new Preview(selection, uri, image, snapshot, true);
        } catch (IOException | RuntimeException error) {
            remove(snapshot);
            throw error;
        }
    }

    void uploaded(String uid) {
        reader.execute(() -> ManagerSignupDrafts.remove(getApplication(), uid, ManagerSignupDrafts.Kind.PROOF));
    }

    // 외부 URI는 선택 후에도 바뀔 수 있으므로 한 번 읽은 바이트로 미리보기와 제출을 모두 처리한다.
    private Preview preparePreview(PendingDocumentSelection selection, Uri source) throws IOException {
        ContentResolver resolver = getApplication().getContentResolver();
        if (!ContentResolver.SCHEME_CONTENT.equals(source.getScheme())) throw new IOException("잘못된 서류 경로");
        String mime = ManagerDocumentUploadPolicy.resolveContentType(resolver, source).toLowerCase(Locale.ROOT);
        String extension = switch (mime) {
            case "image/jpeg" -> ".jpg";
            case "image/png" -> ".png";
            case "image/webp" -> ".webp";
            default -> throw new IOException("허용되지 않은 이미지 형식");
        };
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("서류 저장 공간 없음");
        File snapshot = File.createTempFile("proof-", extension, directory);
        boolean ready = false;
        try {
            try (InputStream in = resolver.openInputStream(source);
                 FileOutputStream out = new FileOutputStream(snapshot)) {
                if (in == null) throw new IOException("서류를 열 수 없음");
                byte[] buffer = new byte[16384];
                long remaining = ManagerDocumentUploadPolicy.MAX_FILE_SIZE_BYTES;
                for (int count; (count = in.read(buffer)) != -1;) {
                    remaining -= count;
                    if (remaining < 0) throw new IOException("이미지 크기 초과");
                    out.write(buffer, 0, count);
                }
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(snapshot.getAbsolutePath(), bounds);
            if (!mime.equals(bounds.outMimeType)) throw new IOException("이미지 형식 불일치");
            Uri local = FileProvider.getUriForFile(getApplication(), authority, snapshot);
            Bitmap image = SignupImageReader.read(resolver, local);
            ready = true;
            return new Preview(selection, local, image, snapshot, false);
        } finally {
            if (!ready) remove(snapshot);
        }
    }

    boolean consumeFailure() {
        boolean value = failed;
        failed = false;
        return value;
    }

    void beginUpload(Preview item) {
        uploading = item.snapshot;
        preview.setValue(null);
    }

    void finishUpload() {
        remove(uploading);
        uploading = null;
    }

    void discard() {
        generation++;
        Preview current = preview.getValue();
        if (current != null) remove(current.snapshot);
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
