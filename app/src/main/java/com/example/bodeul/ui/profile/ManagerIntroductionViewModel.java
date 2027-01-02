package com.example.bodeul.ui.profile;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import android.content.ContentResolver;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import com.example.bodeul.data.ManagerPortrait;
import com.example.bodeul.data.ManagerSignupDrafts;
import com.example.bodeul.data.SignupImageReader;
import java.io.IOException;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

import com.example.bodeul.data.ManagerRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.ManagerPublicProfile;

/** 화면 회전과 잠시 앱을 떠날 때만 초안을 유지한다. 번들·파일에는 기록하지 않는다. */
public final class ManagerIntroductionViewModel extends ViewModel {
    enum Status { READY, READING, SAVING, FAILED, STALE, SAVED, DENIED }

    private final MutableLiveData<Status> status = new MutableLiveData<>(Status.READY);
    private String owner;
    private long version;
    private String draft;
    private int generation;
    private String portrait;
    private String original;
    private String picker;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    boolean photoError;

    LiveData<Status> status() { return status; }

    String bind(String uid, ManagerPublicProfile profile) {
        // 재인증 후 서버에서 다시 읽은 버전이 다르면 이전 글을 새 버전으로 덮어쓸 수 없다.
        if (!uid.equals(owner) || version != profile.version()) {
            clear();
            owner = uid;
            version = profile.version();
            draft = profile.introduction();
            original = portrait = profile.portrait();
        }
        return draft;
    }

    void edit(String text) {
        if (owner != null && status.getValue() != Status.SAVING) draft = text;
    }

    void choose() { picker = owner; }
    String photo() { return portrait; }
    boolean photoChanged() { return owner != null && !java.util.Objects.equals(portrait, original); }

    void replace(String pixels) {
        if (owner == null || status.getValue() == Status.SAVING || status.getValue() == Status.STALE) return;
        portrait = pixels;
        status.setValue(Status.READY);
    }

    void picked(ContentResolver resolver, Uri uri) {
        String account = picker;
        picker = null;
        if (uri != null) readPhoto(account, () -> SignupImageReader.read(resolver, uri));
    }

    void loadSignupPhoto(android.content.Context context, String uid) {
        if (!uid.equals(owner)) return;
        readPhoto(uid, () -> ManagerSignupDrafts.read(context, uid, ManagerSignupDrafts.Kind.PORTRAIT));
    }

    private interface PhotoSource { android.graphics.Bitmap read() throws IOException; }

    private void readPhoto(String account, PhotoSource source) {
        if (account == null || !account.equals(owner)
                || (status.getValue() != Status.READY && status.getValue() != Status.FAILED)) return;
        int request = ++generation;
        status.setValue(Status.READING);
        Handler main = new Handler(Looper.getMainLooper());
        worker.execute(() -> {
            try {
                String pixels = ManagerPortrait.encode(source.read());
                main.post(() -> { if (request == generation) replace(pixels); });
            } catch (IOException | RuntimeException failed) {
                main.post(() -> {
                    if (request != generation) return;
                    photoError = true;
                    status.setValue(Status.READY);
                });
            }
        });
    }

    void submit(ManagerRepository repository, android.app.Application application) {
        if (owner == null || (status.getValue() != Status.READY && status.getValue() != Status.FAILED)) return;
        int attempt = ++generation;
        status.setValue(Status.SAVING);
        RepositoryCallback<ManagerPublicProfile> callback = new RepositoryCallback<ManagerPublicProfile>() {
            @Override public void onSuccess(ManagerPublicProfile result) {
                if (attempt != generation) return;
                if (result == null || result.version() <= version) {
                    onError(null);
                    return;
                }
                if (photoChanged()) {
                    String uid = owner;
                    worker.execute(() -> ManagerSignupDrafts.remove(application, uid, ManagerSignupDrafts.Kind.PORTRAIT));
                }
                discard(Status.SAVED);
            }

            @Override public void onError(String message) {
                if (attempt != generation) return;
                if (ManagerRepository.MESSAGE_MATCH_APPROVAL.equals(message)) {
                    discard(Status.DENIED);
                } else {
                    status.setValue(ManagerRepository.MESSAGE_PROFILE_CHANGED.equals(message) ? Status.STALE : Status.FAILED);
                }
            }
        };
        if (photoChanged()) repository.savePublicPortrait(owner, draft.trim(), version, portrait, callback);
        else repository.saveIntroduction(owner, draft.trim(), version, callback);
    }

    void clear() { discard(Status.READY); }

    private void discard(Status next) {
        generation++;
        owner = null;
        portrait = original = picker = null;
        photoError = false;
        draft = null;
        status.setValue(next);
    }

    @Override protected void onCleared() { clear(); worker.shutdown(); }
}
