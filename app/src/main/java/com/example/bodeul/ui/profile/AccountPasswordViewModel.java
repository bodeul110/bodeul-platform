package com.example.bodeul.ui.profile;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import com.example.bodeul.data.AuthRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.AccountSignInInfo;

/** 회전 중에는 요청 상태만 유지한다. 입력값은 화면이나 계정을 떠날 때 복구하지 않는다. */
public final class AccountPasswordViewModel extends ViewModel {
    enum Status { IDLE, SENDING, SUCCESS, FAILED }
    private final MutableLiveData<Status> status = new MutableLiveData<>(Status.IDLE);
    private AccountSignInInfo account;
    private String error;

    LiveData<Status> status() { return status; }
    String error() { return error; }

    boolean bind(AccountSignInInfo info) {
        if (info == null || !info.canResetPassword()) return false;
        if (account == null) account = info;
        return account.matches(info.getUserId(), info.getEmail());
    }

    void submit(AuthRepository auth, String current, String next) {
        if (account == null || status.getValue() != Status.IDLE) return;
        status.setValue(Status.SENDING);
        auth.changeCurrentAccountPassword(account, current, next, new RepositoryCallback<Void>() {
            @Override public void onSuccess(Void unused) {
                if (account != null) status.setValue(Status.SUCCESS);
            }
            @Override public void onError(String message) {
                if (account == null) return;
                error = message;
                status.setValue(Status.FAILED);
            }
        });
    }

    void clearError() {
        if (status.getValue() != Status.FAILED) return;
        error = null;
        status.setValue(Status.IDLE);
    }

    @Override protected void onCleared() { account = null; }
}
