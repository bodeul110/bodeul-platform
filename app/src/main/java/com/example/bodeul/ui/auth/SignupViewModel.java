package com.example.bodeul.ui.auth;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Patterns;

import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.data.QualificationSamples.Kind;
import com.example.bodeul.data.SignupImageReader;
import com.example.bodeul.data.firebase.FirebasePhoneSignup;
import com.example.bodeul.data.firebase.FirebasePhoneSignup.Result;
import com.example.bodeul.domain.model.SignupTerm;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.util.UserProfileSanitizer;

import java.io.IOException;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class SignupViewModel extends AndroidViewModel {
    enum Step { PHONE, CODE, EMAIL, PASSWORD, PORTRAIT, QUALIFICATION, TERMS, COMPLETE }
    enum Work { NONE, SEND, VERIFY, IMAGE, REGISTER }

    final MutableLiveData<Step> step = new MutableLiveData<>(Step.PHONE);
    final EnumSet<SignupTerm> accepted = EnumSet.noneOf(SignupTerm.class);
    private final FirebasePhoneSignup service;
    private Work work = Work.NONE;
    private long deadline;
    private long retryAt;
    private long verifiedUntil;
    private String phone = "";
    private String email = "";
    private final ExecutorService reader = Executors.newSingleThreadExecutor();
    private Bitmap portrait;
    private Bitmap proof;
    private final EnumMap<Kind, Bitmap> optional = new EnumMap<>(Kind.class);
    private Step picking;
    private Kind pickingKind;
    boolean keepSignupDrafts;
    int error;

    public SignupViewModel(Application application) {
        super(application);
        service = BuildConfig.INTEGRATED_PREVIEW ? null : FirebasePhoneSignup.local(application);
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
            if (service == null) {
                show(Step.EMAIL, 0);
                return;
            }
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
        if (service == null || busy() || step.getValue() != Step.CODE) return;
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

    void password(UserRole role, String password, String repeat) {
        if (step.getValue() != Step.PASSWORD || !verifiedSession()) return;
        if (!SignupForm.validPassword(password)) show(Step.PASSWORD, R.string.signup_password_hint);
        else if (!password.equals(repeat)) show(Step.PASSWORD, R.string.signup_password_error);
        else show(role == UserRole.MANAGER ? Step.PORTRAIT : Step.TERMS, 0);
    }

    Bitmap preview(Step page) {
        if (page == Step.PORTRAIT) return portrait;
        return page == Step.QUALIFICATION ? proof : null;
    }

    Bitmap sample(Kind kind) { return optional.get(kind); }

    void removeSample(Kind kind) {
        if (!busy() && picking == null && step.getValue() == Step.QUALIFICATION && optional.remove(kind) != null) {
            keepSignupDrafts = false;
            show(Step.QUALIFICATION, 0);
        }
    }

    boolean beginPick(Step page) { return beginPick(page, null); }

    boolean beginPick(Step page, Kind kind) {
        if (kind != null && (!BuildConfig.INTEGRATED_PREVIEW || page != Step.QUALIFICATION)) return false;
        if (busy() || picking != null || page != step.getValue()
                || (page != Step.PORTRAIT && page != Step.QUALIFICATION)
                || !verifiedSession()) return false;
        picking = page;
        pickingKind = kind;
        return true;
    }

    void pickFailed() {
        if (picking != null && picking == step.getValue()) show(picking, R.string.manager_signup_picker_error);
        picking = null;
    }

    void picked(Uri uri, Bitmap camera) {
        Step target = picking;
        Kind kind = pickingKind;
        pickingKind = null;
        picking = null;
        if (target == null || target != step.getValue() || busy() || !verifiedSession()) return;
        if (uri == null) {
            if (camera != null) setImage(target, kind, camera);
            return;
        }
        start(Work.IMAGE);
        reader.execute(() -> {
            Bitmap bitmap;
            try {
                bitmap = SignupImageReader.read(getApplication().getContentResolver(), uri);
            } catch (IOException | RuntimeException invalid) {
                bitmap = null;
            }
            Bitmap decoded = bitmap;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (!reader.isShutdown() && target == step.getValue() && verifiedSession()) {
                    setImage(target, kind, decoded);
                }
            });
        });
    }

    private void setImage(Step target, Kind kind, Bitmap image) {
        if (image == null || image.isRecycled()) {
            show(target, R.string.manager_signup_image_error);
            return;
        }
        keepSignupDrafts = false;
        if (kind != null) optional.put(kind, image);
        else if (target == Step.PORTRAIT) portrait = image;
        else proof = image;
        show(target, 0);
    }

    void nextImage(boolean hasPassword) {
        if (busy() || !verifiedSession()) return;
        if (step.getValue() == Step.PORTRAIT && portrait != null) show(Step.QUALIFICATION, 0);
        else if (step.getValue() == Step.QUALIFICATION && portrait != null && proof != null) {
            if (hasPassword) show(Step.TERMS, 0);
            else show(Step.PASSWORD, R.string.manager_signup_password_again);
        }
    }

    private void clearImages() {
        portrait = proof = null;
        optional.clear();
        pickingKind = null;
        keepSignupDrafts = false;
        picking = null;
    }

    void register(UserRole role, String password, String repeat) {
        if (busy() || step.getValue() != Step.TERMS || !verifiedSession()
                || !SignupTerm.requiredAccepted(accepted)
                || (role == UserRole.MANAGER && (portrait == null || proof == null))) return;
        if (!SignupForm.validPassword(password) || !password.equals(repeat)) {
            show(Step.PASSWORD, R.string.signup_password_hint);
            return;
        }
        start(Work.REGISTER);
        FirebasePhoneSignup.Callback finish = result -> {
            clearImages();
            switch (result) {
                case CREATED: show(Step.COMPLETE, 0); break;
                case MAIL_FAILED: show(Step.COMPLETE, R.string.signup_email_pending); break;
                case EMAIL_USED: accepted.clear(); show(Step.EMAIL, R.string.signup_email_used); break;
                default: resetPhone(R.string.signup_error);
            }
        };
        if (service == null) {
            FirebasePhoneSignup.registerPreview(phone, email, password, role, accepted, (result, uid) -> {
                if (role == UserRole.MANAGER && keepSignupDrafts && uid != null &&
                        (result == Result.CREATED || result == Result.MAIL_FAILED)) {
                    savePreviews(uid, result);
                } else finish.accept(result);
            });
        } else service.register(email, password, role, accepted, finish);
    }

    private void savePreviews(String uid, Result result) {
        if (reader.isShutdown()) return;
        Bitmap photoSample = portrait;
        Bitmap proofSample = proof;
        var optionalSamples = new EnumMap<>(optional);
        clearImages();
        reader.execute(() -> {
            boolean saved = com.example.bodeul.data.ManagerSignupDrafts.save(getApplication(), uid, photoSample, proofSample, optionalSamples);
            new Handler(Looper.getMainLooper()).post(() -> {
                if (reader.isShutdown()) return;
                int message = result == Result.MAIL_FAILED
                        ? (saved ? R.string.signup_email_pending : R.string.signup_drafts_email_failed)
                        : (saved ? R.string.signup_drafts_saved : R.string.signup_drafts_failed);
                show(Step.COMPLETE, message);
            });
        });
    }

    private boolean verifiedSession() {
        if (service == null) return !SignupForm.phone(phone).isEmpty();
        if (SystemClock.elapsedRealtime() < verifiedUntil) return true;
        resetPhone(R.string.signup_verified_expired);
        return false;
    }

    void back() {
        if (busy()) return;
        picking = null;
        switch (step.getValue()) {
            case CODE:
            case EMAIL: resetPhone(0); break;
            case PASSWORD: clearImages(); accepted.clear(); show(Step.EMAIL, 0); break;
            case PORTRAIT: show(Step.PASSWORD, 0); break;
            case QUALIFICATION: show(Step.PORTRAIT, 0); break;
            case TERMS: show(proof == null ? Step.PASSWORD : Step.QUALIFICATION, 0); break;
            default: break;
        }
    }

    private void resetPhone(int message) {
        if (service != null) service.reset();
        clearImages();
        accepted.clear();
        email = "";
        deadline = verifiedUntil = 0;
        show(Step.PHONE, message);
    }

    @Override protected void onCleared() {
        reader.shutdownNow();
        clearImages();
        if (service != null) service.close();
    }
}
