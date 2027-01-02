package com.example.bodeul.ui.manager;

import android.app.Application;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;
import com.example.bodeul.data.ManagerSignupDrafts;
import com.example.bodeul.data.QualificationSamples;
import com.example.bodeul.data.QualificationSamples.Kind;
import com.example.bodeul.data.SignupImageReader;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 선택기 복귀와 회전 사이에는 축소본과 선택한 항목만 보관한다. */
public final class OptionalProofDraft extends AndroidViewModel {
    final MutableLiveData<Boolean> changes = new MutableLiveData<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    QualificationSamples store;
    private String owner;
    Kind slot;
    Bitmap pending;
    boolean failed;
    boolean storageError;
    boolean busy;
    private int sequence;

    public OptionalProofDraft(Application app) { super(app); }

    void bind(String uid) {
        QualificationSamples next = QualificationSamples.forOwner(uid);
        if (store != next) {
            clearSelection();
            store = next;
            owner = uid;
            persist(null, null);
        }
    }

    void persist(Kind key, Bitmap image) {
        clearSelection();
        int request = sequence;
        QualificationSamples expected = store;
        String uid = owner;
        busy = true;
        storageError = false;
        worker.execute(() -> {
            try {
                if (key == null) expected.load(getApplication());
                else {
                    expected.set(getApplication(), key, image);
                    if (image != null && expected.get(key) == image) {
                        ManagerSignupDrafts.remove(getApplication(), uid, ManagerSignupDrafts.Kind.optional(key));
                    }
                }
                main.post(() -> finish(request, true));
            } catch (IOException | java.security.GeneralSecurityException | RuntimeException failed) {
                main.post(() -> finish(request, false));
            }
        });
    }

    private void finish(int request, boolean success) {
        if (sequence != request) return;
        busy = false;
        storageError = !success;
        changes.setValue(success);
    }

    void choose(Kind key) {
        clearSelection();
        slot = key;
    }

    boolean signupAvailable(Kind key) {
        return owner != null && ManagerSignupDrafts.available(getApplication(), owner, ManagerSignupDrafts.Kind.optional(key));
    }

    void useSignup(Kind key) {
        choose(key);
        String uid = owner;
        loadSample(() -> ManagerSignupDrafts.read(getApplication(), uid, ManagerSignupDrafts.Kind.optional(key)));
    }

    void picked(Uri uri) {
        if (slot == null) return;
        if (uri == null) {
            clearSelection();
            changes.setValue(false);
            return;
        }
        loadSample(() -> SignupImageReader.read(getApplication().getContentResolver(), uri));
    }

    private interface Source { Bitmap read() throws IOException; }

    private void loadSample(Source sample) {
        int request = ++sequence;
        worker.execute(() -> {
            try {
                var source = sample.read();
                float scale = Math.min(1f, (float) QualificationSamples.MAX_EDGE / Math.max(source.getWidth(), source.getHeight()));
                var thumb = Bitmap.createScaledBitmap(source, Math.max(1, Math.round(source.getWidth() * scale)),
                        Math.max(1, Math.round(source.getHeight() * scale)), true);
                main.post(() -> {
                    if (sequence != request) return;
                    pending = thumb;
                    changes.setValue(true);
                });
            } catch (IOException | RuntimeException invalid) {
                main.post(() -> {
                    if (sequence != request) return;
                    pickFailed();
                });
            }
        });
    }

    void pickFailed() {
        clearSelection();
        failed = true;
        changes.setValue(false);
    }

    void clearSelection() {
        sequence++;
        slot = null;
        pending = null;
        failed = false;
    }

    @Override protected void onCleared() {
        clearSelection();
        worker.shutdown();
    }
}
