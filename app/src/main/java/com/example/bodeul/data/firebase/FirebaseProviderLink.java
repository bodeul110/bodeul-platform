package com.example.bodeul.data.firebase;

import android.app.Activity;

import com.example.bodeul.R;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.AccountSignInInfo;
import com.example.bodeul.domain.model.AccountSignInInfo.Provider;
import com.google.android.gms.tasks.Task;
import com.google.firebase.auth.AuthCredential;
import com.google.firebase.auth.EmailAuthProvider;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException;
import com.google.firebase.auth.FirebaseAuthUserCollisionException;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.FirebaseAuthWebException;
import com.google.firebase.auth.OAuthProvider;
import com.google.firebase.functions.FirebaseFunctions;
import com.kakao.sdk.auth.model.OAuthToken;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/** 추가 로그인 수단을 기존 비밀번호 회원에만 연결한다. 로그인·회원 병합으로 대신하지 않는다. */
final class FirebaseProviderLink {
    static final String APPLE = "apple.com";
    static final String KAKAO = "oidc.kakao";
    private final Activity activity;
    private final FirebaseAuth auth;
    private final FirebaseUser user;
    private final AccountSignInInfo expected;
    private final Provider provider;
    private final String id;
    private final RepositoryCallback<Void> callback;

    FirebaseProviderLink(Activity activity, FirebaseAuth auth, AccountSignInInfo expected, Provider provider,
                         RepositoryCallback<Void> callback) {
        this.activity = activity;
        this.auth = auth;
        this.user = auth.getCurrentUser();
        this.expected = expected;
        this.provider = provider;
        this.id = provider == Provider.APPLE ? APPLE : KAKAO;
        this.callback = callback;
    }

    void change(AuthCredential credential, FirebaseFunctions functions, Consumer<RepositoryCallback<OAuthToken>> select) {
        if (!unchanged()) {
            fail(R.string.final_settings_account_changed);
            return;
        }
        // 연결과 해제 모두 재인증에 성공하고 처음 선택한 계정이 유지될 때만 진행한다.
        user.reauthenticate(credential)
                .addOnCompleteListener(result -> {
                    if (!unchanged()) {
                        fail(R.string.final_settings_account_changed);
                    } else if (!result.isSuccessful()) {
                        fail(result.getException() instanceof FirebaseAuthInvalidCredentialsException
                                ? R.string.account_password_incorrect : R.string.account_link_failed);
                    } else if (expected.has(provider)) {
                        user.unlink(id).addOnCompleteListener(task -> finish(task, null));
                    } else if (provider == Provider.APPLE) {
                        if (auth.getPendingAuthResult() != null) {
                            fail(R.string.account_link_failed);
                            return;
                        }
                        user.startActivityForLinkWithProvider(activity, OAuthProvider.newBuilder(APPLE, auth).build())
                                .addOnCompleteListener(task -> finish(task, null));
                    } else {
                        select.accept(new RepositoryCallback<>() {
                            @Override public void onSuccess(OAuthToken token) { connectKakao(token, functions); }
                            @Override public void onError(String message) { callback.onError(message); }
                        });
                    }
                });
    }

    private void connectKakao(OAuthToken token, FirebaseFunctions functions) {
        String identity = token.getIdToken();
        if (!unchanged() || identity == null || identity.isEmpty()) {
            fail(R.string.account_link_failed);
            return;
        }
        Map<String, Object> payload = new HashMap<>();
        payload.put("intent", "LINK");
        payload.put("accessToken", token.getAccessToken());
        user.getIdToken(true).addOnCompleteListener(refresh -> {
            if (!refresh.isSuccessful() || !unchanged()) {
                fail(R.string.final_settings_account_changed);
                return;
            }
            functions.getHttpsCallable("kakaoCustomToken").call(payload).addOnCompleteListener(check -> {
                if (!unchanged()) {
                    fail(R.string.final_settings_account_changed);
                    return;
                }
                if (!check.isSuccessful() || !(check.getResult().getData() instanceof Map<?, ?> data)
                        || !Boolean.TRUE.equals(data.get("eligible")) || !(data.get("subject") instanceof String subject)
                        || !subject.matches("[1-9][0-9]{0,18}")) {
                    fail(R.string.account_link_unverified);
                    return;
                }
                user.linkWithCredential(OAuthProvider.newCredentialBuilder(KAKAO).setIdToken(identity).build())
                        .addOnCompleteListener(task -> finish(task, subject));
            });
        });
    }

    private void finish(Task<?> task, String subject) {
        if (!task.isSuccessful()) {
            if (task.getException() instanceof FirebaseAuthUserCollisionException) fail(R.string.account_link_taken);
            else if (task.getException() instanceof FirebaseAuthWebException web
                    && "ERROR_WEB_CONTEXT_CANCELED".equals(web.getErrorCode())) fail(R.string.account_link_cancelled);
            else fail(R.string.account_link_failed);
            return;
        }
        if (!sameMember() || linked(id) == expected.has(provider)
                || (subject != null && user.getProviderData().stream().noneMatch(info ->
                id.equals(info.getProviderId()) && subject.equals(info.getUid())))) {
            fail(R.string.account_link_failed);
            return;
        }
        callback.onSuccess(null);
    }

    private boolean sameMember() {
        return user != null && user == auth.getCurrentUser() && user.isEmailVerified()
                && expected.matches(user.getUid(), user.getEmail()) && linked(EmailAuthProvider.PROVIDER_ID);
    }

    private boolean linked(String providerId) {
        return user.getProviderData().stream().anyMatch(info -> providerId.equals(info.getProviderId()));
    }

    private boolean unchanged() {
        return !activity.isDestroyed() && !activity.isFinishing() && sameMember()
                && expected.canManage(provider) && expected.has(provider) == linked(id);
    }

    private void fail(int message) { callback.onError(activity.getString(message)); }
}
