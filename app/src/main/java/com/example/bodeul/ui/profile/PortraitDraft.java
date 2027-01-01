package com.example.bodeul.ui.profile;

import android.app.Application;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;
import com.example.bodeul.R;
import com.example.bodeul.data.AuthRepository;
import com.example.bodeul.data.ProfileThumbnail;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.SignupImageReader;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 사진 선택기가 화면을 가려도 초안은 같은 계정에서만 복구한다. 원본과 URI는 저장하지 않는다. */
public final class PortraitDraft extends AndroidViewModel {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    final MutableLiveData<Integer> changes = new MutableLiveData<>(0);
    private int version;
    private String owner;
    private String pickerOwner;
    byte[] photo;
    boolean edited;
    boolean busy;
    boolean saved;
    int error;

    public PortraitDraft(Application app) { super(app); }

    void bind(String uid, AuthRepository auth) {
        if (uid.equals(owner)) return;
        clear();
        owner = uid;
        int request = version;
        auth.loadOwnPhoto(uid, new RepositoryCallback<byte[]>() {
            @Override public void onSuccess(byte[] data) {
                if (request != version) return;
                photo = data;
                notifyUi();
            }
            @Override public void onError(String message) {
                if (request == version) fail(R.string.portrait_read_failure);
            }
        });
    }

    void picking() { pickerOwner = owner; }

    void picked(Uri uri) {
        String uid = pickerOwner;
        pickerOwner = null;
        if (uri == null || uid == null || !uid.equals(owner) || busy) return;
        int request = ++version;
        busy = true;
        notifyUi();
        worker.execute(() -> {
            try {
                var image = SignupImageReader.read(getApplication().getContentResolver(), uri);
                byte[] result = ProfileThumbnail.encode(image);
                main.post(() -> { if (version == request) replace(result); });
            } catch (IOException | RuntimeException failed) {
                main.post(() -> { if (version == request) fail(R.string.portrait_failure); });
            }
        });
    }

    void replace(byte[] value) {
        version++;
        photo = value;
        edited = true;
        busy = false;
        error = 0;
        notifyUi();
    }

    void save(String uid, AuthRepository auth) {
        if (!uid.equals(owner) || busy || !edited) return;
        int request = ++version;
        busy = true;
        notifyUi();
        auth.saveOwnPhoto(uid, photo, new RepositoryCallback<Void>() {
            @Override public void onSuccess(Void ignored) {
                if (request != version) return;
                saved = true;
                busy = false;
                notifyUi();
            }
            @Override public void onError(String message) {
                if (version == request) fail(R.string.portrait_save_failure);
            }
        });
    }

    private void fail(int reason) {
        busy = false;
        error = reason;
        notifyUi();
    }

    private void notifyUi() { changes.setValue(version); }

    void clear() {
        version++;
        owner = pickerOwner = null;
        photo = null;
        busy = saved = edited = false;
        error = 0;
    }

    @Override protected void onCleared() {
        clear();
        worker.shutdownNow();
    }
}
