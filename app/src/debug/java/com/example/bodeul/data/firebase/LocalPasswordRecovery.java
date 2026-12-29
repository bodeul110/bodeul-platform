package com.example.bodeul.data.firebase;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.example.bodeul.data.PasswordRecovery;
import com.google.firebase.auth.FirebaseAuth;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.function.Consumer;

/** 가상 메일함은 코드 확인만 담당하고 새 비밀번호는 Auth 에뮬레이터에만 전달한다. */
public final class LocalPasswordRecovery implements PasswordRecovery.ByCode {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final FirebaseAuth auth;
    private String email, session, action;
    private int generation;

    public LocalPasswordRecovery(Context context) {
        auth = FirebaseAuth.getInstance(FirebasePhoneSignup.localApp(context));
    }

    @Override public void request(String address, Callback callback) {
        clear();
        if (auth.getCurrentUser() != null || !address.endsWith("@example.invalid")) {
            callback.accept(Result.FAILED);
            return;
        }
        email = address;
        post("request", null, reply -> {
            session = reply.optString("session");
            callback.accept(!session.isEmpty() ? Result.SENT : "limited".equals(reply.optString("error"))
                    ? Result.LIMITED : Result.FAILED);
        });
    }

    @Override public void verify(String digits, Callback callback) {
        int id = generation;
        post("verify", digits, reply -> {
            String token = reply.optString("action");
            if (token.isEmpty()) {
                String error = reply.optString("error");
                callback.accept("wrong".equals(error) ? Result.INVALID
                        : "expired".equals(error) ? Result.EXPIRED : Result.FAILED);
                return;
            }
            auth.verifyPasswordResetCode(token).addOnCompleteListener(check -> {
                if (generation != id) return;
                if (check.isSuccessful() && email.equals(check.getResult()) && auth.getCurrentUser() == null) {
                    action = token;
                    callback.accept(Result.VERIFIED);
                } else callback.accept(Result.EXPIRED);
            });
        });
    }

    @Override public void change(String password, Callback callback) {
        if (action == null || auth.getCurrentUser() != null) { callback.accept(Result.EXPIRED); return; }
        int id = generation;
        String token = action;
        action = null;
        auth.confirmPasswordReset(token, password).addOnCompleteListener(change -> {
            if (generation != id) return;
            clear();
            callback.accept(change.isSuccessful() ? Result.CHANGED : Result.FAILED);
        });
    }

    private void post(String path, String digits, Consumer<JSONObject> done) {
        JSONObject body = new JSONObject();
        try {
            body.put("email", email);
            if (digits != null) body.put("session", session).put("code", digits);
        } catch (JSONException invalid) {
            done.accept(new JSONObject());
            return;
        }
        int id = generation;
        new Thread(() -> {
            JSONObject reply;
            try {
                reply = LocalRecoveryMailbox.exchange(path, body);
            } catch (Exception unavailable) {
                reply = new JSONObject();
            }
            JSONObject result = reply;
            main.post(() -> { if (id == generation) done.accept(result); });
        }, "local-recovery").start();
    }

    @Override public void clear() {
        generation++;
        email = session = action = null;
    }
}
