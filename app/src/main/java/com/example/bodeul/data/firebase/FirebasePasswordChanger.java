package com.example.bodeul.data.firebase;

import android.content.Context;
import com.example.bodeul.R;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.AccountSignInInfo;
import com.example.bodeul.domain.model.PasswordChangePolicy;
import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.FirebaseTooManyRequestsException;
import com.google.firebase.auth.EmailAuthProvider;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException;
import com.google.firebase.auth.FirebaseAuthInvalidUserException;
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException;
import com.google.firebase.auth.FirebaseAuthWeakPasswordException;
import com.google.firebase.auth.FirebaseUser;

final class FirebasePasswordChanger {
    private final Context context;
    private final FirebaseAuth auth;

    FirebasePasswordChanger(Context context, FirebaseAuth auth) {
        this.context = context.getApplicationContext();
        this.auth = auth;
    }

    void change(AccountSignInInfo expected, String current, String next, RepositoryCallback<Void> callback) {
        FirebaseUser user = auth.getCurrentUser();
        if (!matches(user, expected)) {
            callback.onError(context.getString(R.string.final_settings_account_changed));
            return;
        }
        if (PasswordChangePolicy.checkNewPassword(current, next) != PasswordChangePolicy.Result.VALID) {
            callback.onError(context.getString(R.string.account_password_weak));
            return;
        }

        // 다시 로그인하면 앱 세션이 교체된다. 처음 확인한 사용자만 재인증하고 응답마다 대조한다.
        user.reauthenticate(EmailAuthProvider.getCredential(expected.getEmail(), current))
                .addOnCompleteListener(reauth -> {
                    if (!matches(user, expected)) {
                        callback.onError(context.getString(R.string.final_settings_account_changed));
                    } else if (!reauth.isSuccessful()) {
                        callback.onError(message(reauth.getException(), false));
                    } else {
                        user.updatePassword(next).addOnCompleteListener(update -> {
                            if (!matches(user, expected)) {
                                callback.onError(context.getString(R.string.final_settings_account_changed));
                            } else if (!update.isSuccessful()) {
                                callback.onError(message(update.getException(), true));
                            } else {
                                callback.onSuccess(null);
                            }
                        });
                    }
                });
    }

    private boolean matches(FirebaseUser user, AccountSignInInfo expected) {
        return user != null && auth.getCurrentUser() == user
                && expected != null && expected.canResetPassword()
                && expected.matches(user.getUid(), user.getEmail())
                && user.getProviderData().stream()
                    .anyMatch(info -> EmailAuthProvider.PROVIDER_ID.equals(info.getProviderId()));
    }

    private String message(Exception error, boolean updating) {
        int id = R.string.account_password_failed;
        if (error instanceof FirebaseTooManyRequestsException) {
            id = R.string.account_password_throttled;
        } else if (error instanceof FirebaseAuthWeakPasswordException) {
            id = R.string.account_password_weak;
        } else if (error instanceof FirebaseAuthInvalidUserException
                || error instanceof FirebaseAuthRecentLoginRequiredException) {
            id = R.string.final_settings_account_changed;
        } else if (!updating && error instanceof FirebaseAuthInvalidCredentialsException) {
            id = R.string.account_password_incorrect;
        } else if (updating && error instanceof FirebaseNetworkException) {
            id = R.string.account_password_network;
        }
        return context.getString(id);
    }
}
