package com.example.bodeul.ui.auth;

import android.app.Activity;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import com.example.bodeul.data.AuthRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;

/** 외부 인증 앱에서 돌아올 때나 화면이 재생성될 때도 같은 요청을 다시 보내지 않는다. */
public final class QuickStartViewModel extends ViewModel implements RepositoryCallback<User> {
    enum Status { IDLE, LOADING, SUCCESS, FAILED }
    private final MutableLiveData<Status> status = new MutableLiveData<>(Status.IDLE);
    private User user;
    private String message;

    LiveData<Status> status() { return status; }
    User user() { return user; }

    void submit(AuthRepository auth, Activity host, QuickStartRoleActivity.Provider provider, UserRole role) {
        if (status.getValue() != Status.IDLE || role == null || role == UserRole.ADMIN) return;
        status.setValue(Status.LOADING);
        if (provider == QuickStartRoleActivity.Provider.KAKAO) {
            auth.signInWithKakao(host, role, this);
        } else {
            auth.signInWithGoogle(host, role, this);
        }
    }

    @Override public void onSuccess(User result) {
        user = result;
        status.setValue(Status.SUCCESS);
    }

    @Override public void onError(String error) {
        message = error;
        status.setValue(Status.FAILED);
    }

    String takeMessage() {
        status.setValue(Status.IDLE);
        String result = message;
        message = null;
        return result;
    }
}
