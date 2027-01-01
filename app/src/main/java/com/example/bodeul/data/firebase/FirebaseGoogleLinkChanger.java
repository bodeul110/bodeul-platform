package com.example.bodeul.data.firebase;

import android.app.Activity;
import com.example.bodeul.R;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.AccountSignInInfo;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import com.google.firebase.auth.EmailAuthProvider;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException;
import com.google.firebase.auth.FirebaseAuthUserCollisionException;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.GoogleAuthProvider;
import java.util.function.Consumer;

/** 로그인 계정 교체나 사용자 병합 없이 이메일 사용자의 구글 로그인 수단만 변경한다. */
final class FirebaseGoogleLinkChanger {
    private final FirebaseAuth auth;
    private final Activity activity;
    private final AccountSignInInfo expected;
    private final RepositoryCallback<Void> callback;
    private final FirebaseUser user;

    FirebaseGoogleLinkChanger(FirebaseAuth auth, Activity activity, AccountSignInInfo expected,
                              RepositoryCallback<Void> callback) {
        this.auth = auth;
        this.activity = activity;
        this.expected = expected;
        this.callback = callback;
        this.user = auth.getCurrentUser();
    }

    void change(String password, Consumer<RepositoryCallback<GoogleIdTokenCredential>> selectAccount) {
        if (!stillCurrent() || password == null || password.isEmpty()) {
            fail(R.string.final_settings_account_changed);
            return;
        }
        user.reauthenticate(EmailAuthProvider.getCredential(expected.getEmail(), password))
                .addOnCompleteListener(result -> {
                    if (!stillCurrent()) {
                        fail(R.string.final_settings_account_changed);
                    } else if (!result.isSuccessful()) {
                        fail(result.getException() instanceof FirebaseAuthInvalidCredentialsException
                                ? R.string.account_password_incorrect : R.string.google_link_failed);
                    } else if (expected.has(AccountSignInInfo.Provider.GOOGLE)) {
                        user.unlink(GoogleAuthProvider.PROVIDER_ID).addOnCompleteListener(task ->
                                finish(task.isSuccessful(), task.getException()));
                    } else {
                        selectAccount.accept(new RepositoryCallback<>() {
                            @Override public void onSuccess(GoogleIdTokenCredential google) { link(google); }
                            @Override public void onError(String reason) { fail(R.string.google_link_selection_failed); }
                        });
                    }
                });
    }

    private void link(GoogleIdTokenCredential google) {
        if (!stillCurrent()) {
            fail(R.string.final_settings_account_changed);
        } else if (!expected.canLinkGoogle(google.getId())) {
            fail(R.string.google_link_email_mismatch);
        } else {
            user.linkWithCredential(GoogleAuthProvider.getCredential(google.getIdToken(), null))
                    .addOnCompleteListener(task -> finish(task.isSuccessful(), task.getException()));
        }
    }

    private boolean stillCurrent() {
        return !activity.isFinishing() && !activity.isDestroyed() && sameEmailAccount()
                && hasProvider(GoogleAuthProvider.PROVIDER_ID) == expected.has(AccountSignInInfo.Provider.GOOGLE);
    }

    private boolean sameEmailAccount() {
        return user != null && user == auth.getCurrentUser() && expected != null && expected.canManageGoogle()
                && expected.matches(user.getUid(), user.getEmail()) && user.isEmailVerified()
                && hasProvider(EmailAuthProvider.PROVIDER_ID);
    }

    private boolean hasProvider(String id) {
        return user.getProviderData().stream().anyMatch(provider -> id.equals(provider.getProviderId()));
    }

    private void finish(boolean success, Exception error) {
        if (!sameEmailAccount()) fail(R.string.final_settings_account_changed);
        else if (error instanceof FirebaseAuthUserCollisionException) fail(R.string.google_link_conflict);
        else if (!success || hasProvider(GoogleAuthProvider.PROVIDER_ID) == expected.has(AccountSignInInfo.Provider.GOOGLE)) {
            fail(R.string.google_link_failed);
        } else callback.onSuccess(null);
    }

    private void fail(int message) { callback.onError(activity.getString(message)); }
}
