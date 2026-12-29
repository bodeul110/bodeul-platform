package com.example.bodeul.ui.auth;

import android.app.Activity;
import android.app.Application;
import android.os.SystemClock;
import android.util.Patterns;

import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;

import com.example.bodeul.R;
import com.example.bodeul.data.firebase.FirebasePhoneSignup;
import com.example.bodeul.data.firebase.FirebasePhoneSignup.Result;
import com.example.bodeul.domain.model.SignupTerm;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.util.UserProfileSanitizer;

import java.util.EnumSet;

public final class SignupViewModel extends AndroidViewModel {
    enum Step { PHONE, CODE, EMAIL, PASSWORD, TERMS, COMPLETE }
    enum Work { NONE, SEND, VERIFY, REGISTER }

    final MutableLiveData<Step> step = new MutableLiveData<>(Step.PHONE);
    final EnumSet<SignupTerm> accepted = EnumSet.noneOf(SignupTerm.class);
    private final FirebasePhoneSignup service;
    private Work work = Work.NONE;
    private long deadline;
    private long retryAt;
    private long verifiedUntil;
    private String phone = "";
    private String email = "";
    int error;

    public SignupViewModel(Application application) {
        super(application);
        service = FirebasePhoneSignup.local(application);
    }

    String value() {
        if (step.getValue() == Step.PHONE) return phone;
        if (step.getValue() == Step.EMAIL) return email;
        return "";
    }

    private void show(Step page, int message) {
        work = Work.NONE;
        error = message;
        step.setValue(page);
    }

    private void start(Work operation) {
        work = operation;
        error = 0;
        step.setValue(step.getValue());
    }

    boolean busy() { return work != Work.NONE; }

    int waitSeconds() { return SignupForm.secondsLeft(retryAt, SystemClock.elapsedRealtime()); }

    String countdown() { return SignupForm.remaining(deadline, SystemClock.elapsedRealtime()); }

    boolean expired() { return SystemClock.elapsedRealtime() >= deadline; }

    void send(Activity host, String number) {
        if (busy() || waitSeconds() > 0) return;
        if (step.getValue() == Step.PHONE) {
            String normalized = SignupForm.phone(number);
            if (normalized.isEmpty()) {
                show(Step.PHONE, R.string.signup_phone_error);
                return;
            }
            phone = normalized;
        } else if (step.getValue() != Step.CODE) return;

        start(Work.SEND);
        service.send(host, phone, result -> {
            if (result == Result.SENT) {
                long now = SystemClock.elapsedRealtime();
                retryAt = now + SignupForm.RETRY_DELAY;
                deadline = now + SignupForm.CODE_LIFETIME;
                show(Step.CODE, 0);
            } else if (result == Result.VERIFIED || result == Result.PHONE_USED) {
                verified(result);
            } else {
                show(Step.PHONE, result == Result.LIMITED ? R.string.signup_code_limit : R.string.signup_send_error);
            }
        });
    }

    void stopSending() {
        // Firebase의 Activity 콜백은 onStop 이후 더 이상 도착하지 않는다.
        if (work == Work.SEND) {
            service.reset();
            show(Step.PHONE, R.string.signup_code_restore);
        }
    }

    void verify(String code) {
        if (busy() || step.getValue() != Step.CODE) return;
        if (expired() || !SignupForm.validCode(code)) {
            show(Step.CODE, expired() ? R.string.signup_code_expired : R.string.signup_code_error);
            return;
        }
        start(Work.VERIFY);
        service.verify(code, this::verified);
    }

    private void verified(Result result) {
        if (result == Result.PHONE_USED) {
            resetPhone(R.string.signup_phone_used);
        } else if (step.getValue() == Step.CODE && expired()) {
            resetPhone(R.string.signup_code_expired);
        } else if (result == Result.VERIFIED) {
            verifiedUntil = SystemClock.elapsedRealtime() + SignupForm.VERIFIED_LIFETIME;
            show(Step.EMAIL, 0);
        } else {
            show(Step.CODE, result == Result.LIMITED ? R.string.signup_code_limit
                    : result == Result.WRONG_CODE ? R.string.signup_code_error : R.string.signup_error);
        }
    }

    void email(String input) {
        if (step.getValue() != Step.EMAIL || !verifiedSession()) return;
        email = UserProfileSanitizer.normalizeEmail(input);
        if (email.length() > 254 || !Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            show(Step.EMAIL, R.string.signup_email_error);
            return;
        }
        show(Step.PASSWORD, 0);
    }

    void password(String password, String repeat) {
        if (step.getValue() != Step.PASSWORD || !verifiedSession()) return;
        if (!SignupForm.validPassword(password)) show(Step.PASSWORD, R.string.signup_password_hint);
        else if (!password.equals(repeat)) show(Step.PASSWORD, R.string.signup_password_error);
        else show(Step.TERMS, 0);
    }

    void register(UserRole role, String password, String repeat) {
        if (busy() || step.getValue() != Step.TERMS || !verifiedSession()
                || !SignupTerm.requiredAccepted(accepted)) return;
        if (!SignupForm.validPassword(password) || !password.equals(repeat)) {
            show(Step.PASSWORD, R.string.signup_password_hint);
            return;
        }
        start(Work.REGISTER);
        service.register(email, password, role, accepted, result -> {
            switch (result) {
                case CREATED: show(Step.COMPLETE, 0); break;
                case MAIL_FAILED: show(Step.COMPLETE, R.string.signup_email_pending); break;
                case EMAIL_USED: accepted.clear(); show(Step.EMAIL, R.string.signup_email_used); break;
                default: resetPhone(R.string.signup_error);
            }
        });
    }

    private boolean verifiedSession() {
        if (SystemClock.elapsedRealtime() < verifiedUntil) return true;
        resetPhone(R.string.signup_verified_expired);
        return false;
    }

    void back() {
        if (busy()) return;
        switch (step.getValue()) {
            case CODE:
            case EMAIL: resetPhone(0); break;
            case PASSWORD: accepted.clear(); show(Step.EMAIL, 0); break;
            case TERMS: show(Step.PASSWORD, 0); break;
            default: break;
        }
    }

    private void resetPhone(int message) {
        service.reset();
        accepted.clear();
        email = "";
        deadline = verifiedUntil = 0;
        show(Step.PHONE, message);
    }

    @Override protected void onCleared() { service.close(); }
}
