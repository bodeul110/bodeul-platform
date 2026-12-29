package com.example.bodeul.ui.auth;

import android.os.SystemClock;
import android.util.Patterns;

import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.example.bodeul.R;
import com.example.bodeul.data.PasswordRecovery;
import com.example.bodeul.data.PasswordRecovery.Result;
import com.example.bodeul.util.UserProfileSanitizer;

public final class PasswordRecoveryViewModel extends ViewModel {
    enum Step { EMAIL, LINK, CODE, PASSWORD, COMPLETE }
    final MutableLiveData<Step> page = new MutableLiveData<>(Step.EMAIL);
    private PasswordRecovery service;
    private long retryAt, deadline;
    private boolean closed;
    boolean busy;
    String email = "";
    int error;

    void init(PasswordRecovery recovery, String prefill) {
        if (service != null) return;
        service = recovery;
        email = UserProfileSanitizer.normalizeEmail(prefill);
    }

    boolean byCode() { return service instanceof PasswordRecovery.ByCode; }
    boolean localOnly() { return byCode() && ((PasswordRecovery.ByCode) service).localOnly(); }
    int waitSeconds() { return SignupForm.secondsLeft(retryAt, SystemClock.elapsedRealtime()); }
    String remaining() { return SignupForm.remaining(deadline, SystemClock.elapsedRealtime()); }
    boolean expired() { return SystemClock.elapsedRealtime() >= deadline; }

    private void show(Step step, int message) {
        busy = false;
        error = message;
        page.setValue(step);
    }

    private void start() {
        busy = true;
        error = 0;
        page.setValue(page.getValue());
    }

    void request(String raw) {
        Step current = page.getValue();
        if (busy || waitSeconds() > 0 || current == Step.PASSWORD || current == Step.COMPLETE) return;
        String value = UserProfileSanitizer.normalizeEmail(raw);
        if (value.length() > 254 || !Patterns.EMAIL_ADDRESS.matcher(value).matches()) {
            show(Step.EMAIL, R.string.error_email_invalid);
            return;
        }
        if (localOnly() && !value.matches("[a-z0-9._+-]{1,64}@example[.]invalid")) {
            show(Step.EMAIL, R.string.recovery_local_only);
            return;
        }
        email = value;
        start();
        long requestedAt = SystemClock.elapsedRealtime();
        service.request(value, result -> {
            if (closed) return;
            if (result == Result.LINK || result == Result.SENT) {
                long now = SystemClock.elapsedRealtime();
                retryAt = now + SignupForm.RETRY_DELAY;
                deadline = (localOnly() ? now : requestedAt) + SignupForm.CODE_LIFETIME;
                show(result == Result.LINK ? Step.LINK : Step.CODE, 0);
            } else {
                if (result == Result.LIMITED) retryAt = SystemClock.elapsedRealtime() + SignupForm.RETRY_DELAY;
                show(Step.EMAIL, result == Result.LIMITED ? R.string.signup_code_limit
                        : result == Result.UNAVAILABLE ? R.string.recovery_unavailable
                        : localOnly() ? R.string.recovery_local_failed : R.string.recovery_mail_failed);
            }
        });
    }

    void verify(String digits) {
        if (busy || page.getValue() != Step.CODE || !byCode()) return;
        if (expired() || !SignupForm.validCode(digits)) {
            show(Step.CODE, expired() ? R.string.signup_code_expired : R.string.signup_code_error);
            return;
        }
        start();
        ((PasswordRecovery.ByCode) service).verify(digits, result -> {
            if (closed) return;
            if (result == Result.VERIFIED && !expired()) {
                deadline = SystemClock.elapsedRealtime() + SignupForm.VERIFIED_LIFETIME;
                show(Step.PASSWORD, 0);
            } else if (result == Result.EXPIRED || expired()) {
                restart(R.string.signup_code_expired);
            } else {
                show(Step.CODE, result == Result.INVALID ? R.string.signup_code_error
                        : localOnly() ? R.string.recovery_local_failed : R.string.recovery_verify_failed);
            }
        });
    }

    void change(String password, String repeat) {
        if (busy || page.getValue() != Step.PASSWORD || !byCode()) return;
        if (expired()) { restart(R.string.signup_code_expired); return; }
        if (!SignupForm.validPassword(password)) { show(Step.PASSWORD, R.string.signup_password_hint); return; }
        if (!password.equals(repeat)) { show(Step.PASSWORD, R.string.signup_password_error); return; }
        start();
        ((PasswordRecovery.ByCode) service).change(password, result -> {
            if (closed) return;
            if (result == Result.CHANGED) show(Step.COMPLETE, 0);
            else restart(result == Result.EXPIRED ? R.string.signup_code_expired : R.string.recovery_change_failed);
        });
    }

    void restart(int message) {
        if (byCode()) ((PasswordRecovery.ByCode) service).clear();
        deadline = 0;
        show(Step.EMAIL, message);
    }

    @Override protected void onCleared() {
        closed = true;
        if (byCode()) ((PasswordRecovery.ByCode) service).clear();
    }
}
