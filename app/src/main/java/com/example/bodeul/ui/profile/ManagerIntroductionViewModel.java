package com.example.bodeul.ui.profile;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.example.bodeul.data.ManagerRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.ManagerPublicProfile;

/** 화면 회전과 잠시 앱을 떠날 때만 초안을 유지한다. 번들·파일에는 기록하지 않는다. */
public final class ManagerIntroductionViewModel extends ViewModel {
    enum Status { READY, SAVING, FAILED, STALE, SAVED, DENIED }

    private final MutableLiveData<Status> status = new MutableLiveData<>(Status.READY);
    private String owner;
    private long version;
    private String draft;
    private int generation;

    LiveData<Status> status() { return status; }

    String bind(String uid, ManagerPublicProfile profile) {
        // 재인증 후 서버에서 다시 읽은 버전이 다르면 이전 글을 새 버전으로 덮어쓸 수 없다.
        if (!uid.equals(owner) || version != profile.version()) {
            clear();
            owner = uid;
            version = profile.version();
            draft = profile.introduction();
        }
        return draft;
    }

    void edit(String text) {
        if (owner != null && status.getValue() != Status.SAVING) draft = text;
    }

    void submit(ManagerRepository repository) {
        if (owner == null || (status.getValue() != Status.READY && status.getValue() != Status.FAILED)) return;
        int attempt = ++generation;
        status.setValue(Status.SAVING);
        repository.saveIntroduction(owner, draft.trim(), version, new RepositoryCallback<ManagerPublicProfile>() {
            @Override public void onSuccess(ManagerPublicProfile result) {
                if (attempt != generation) return;
                if (result == null || result.version() <= version) {
                    onError(null);
                    return;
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
        });
    }

    void clear() { discard(Status.READY); }

    private void discard(Status next) {
        generation++;
        owner = null;
        draft = null;
        status.setValue(next);
    }

    @Override protected void onCleared() { clear(); }
}
