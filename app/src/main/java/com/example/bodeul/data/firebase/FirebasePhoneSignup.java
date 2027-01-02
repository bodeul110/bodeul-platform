package com.example.bodeul.data.firebase;

import android.app.Activity;
import android.content.Context;

import androidx.annotation.NonNull;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.domain.model.SignupTerm;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.util.UserProfileSanitizer;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseException;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.FirebaseTooManyRequestsException;
import com.google.firebase.auth.EmailAuthProvider;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException;
import com.google.firebase.auth.FirebaseAuthUserCollisionException;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.PhoneAuthCredential;
import com.google.firebase.auth.PhoneAuthOptions;
import com.google.firebase.auth.PhoneAuthProvider;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreSettings;
import com.google.firebase.firestore.MemoryCacheSettings;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** 휴대폰 인증 세션은 앱의 일반 로그인 세션과 공유하지 않는다. */
public final class FirebasePhoneSignup {
    private static final String APP = "demo-bodeul-signup";
    private final FirebaseAuth auth;
    private final FirebaseFirestore db;
    private String verificationId;
    private PhoneAuthProvider.ForceResendingToken resendToken;
    private String destination;
    private FirebaseUser pending;
    private int request;
    private boolean closed;

    public enum Result { SENT, VERIFIED, WRONG_CODE, PHONE_USED, EMAIL_USED, LIMITED, FAILED, CREATED, MAIL_FAILED }
    public interface Callback { void accept(Result result); }

    public static FirebasePhoneSignup local(Context context) {
        FirebaseApp app = localApp(context);
        return new FirebasePhoneSignup(FirebaseAuth.getInstance(app), FirebaseFirestore.getInstance(app));
    }

    static synchronized FirebaseApp localApp(Context context) {
        if (!BuildConfig.DEBUG || !BuildConfig.PHONE_SIGNUP_EMULATOR) {
            throw new IllegalStateException("로컬 회원가입 전용 빌드가 아닙니다.");
        }
        FirebaseApp app;
        try {
            app = FirebaseApp.getInstance(APP);
        } catch (IllegalStateException missing) {
            FirebaseOptions options = new FirebaseOptions.Builder()
                    .setProjectId(APP).setApplicationId("1:1234567890:android:0123456789abcdef")
                    .setApiKey("demo-bodeul-signup").build();
            app = FirebaseApp.initializeApp(context.getApplicationContext(), options, APP);
            FirebaseAuth.getInstance(app).useEmulator("127.0.0.1", 9909);
            FirebaseFirestore store = FirebaseFirestore.getInstance(app);
            store.setFirestoreSettings(new FirebaseFirestoreSettings.Builder()
                    .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build()).build());
            store.useEmulator("127.0.0.1", 8919);
        }
        return app;
    }

    private FirebasePhoneSignup(FirebaseAuth auth, FirebaseFirestore db) {
        this.auth = auth;
        this.db = db;
        auth.signOut();
        auth.setLanguageCode("ko");
    }

    public void send(Activity host, String phone, Callback callback) {
        int id = ++request;
        verificationId = null;
        String number = "+82" + phone.substring(1);
        if (!number.equals(destination)) resendToken = null;
        destination = number;
        PhoneAuthOptions.Builder builder = PhoneAuthOptions.newBuilder(auth)
                .setPhoneNumber(number).setActivity(host).setTimeout(0L, TimeUnit.SECONDS)
                .setCallbacks(new PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                    @Override public void onCodeSent(@NonNull String session,
                            @NonNull PhoneAuthProvider.ForceResendingToken token) {
                        if (request != id || closed) return;
                        verificationId = session;
                        resendToken = token;
                        callback.accept(Result.SENT);
                    }

                    @Override public void onVerificationCompleted(@NonNull PhoneAuthCredential credential) {
                        if (request == id && !closed) authenticate(credential, callback);
                    }

                    @Override public void onVerificationFailed(@NonNull FirebaseException error) {
                        if (request == id && !closed) callback.accept(failure(error));
                    }
                });
        if (resendToken != null) builder.setForceResendingToken(resendToken);
        PhoneAuthProvider.verifyPhoneNumber(builder.build());
    }

    public void verify(String code, Callback callback) {
        if (verificationId == null) {
            callback.accept(Result.WRONG_CODE);
            return;
        }
        authenticate(PhoneAuthProvider.getCredential(verificationId, code), callback);
    }

    private void authenticate(PhoneAuthCredential credential, Callback callback) {
        // getCredential은 객체만 만든다. Firebase가 실제로 수락한 새 번호만 가입에 사용한다.
        int id = ++request;
        auth.signInWithCredential(credential).addOnSuccessListener(result -> {
            FirebaseUser user = result.getUser();
            boolean fresh = user != null && result.getAdditionalUserInfo() != null
                    && result.getAdditionalUserInfo().isNewUser();
            if (closed || id != request || !fresh || !destination.equals(user.getPhoneNumber())) {
                if (fresh) discard(user);
                else if (user != null && current(user)) auth.signOut();
                if (!closed && id == request) callback.accept(Result.PHONE_USED);
                return;
            }
            pending = user;
            verificationId = null;
            callback.accept(Result.VERIFIED);
        }).addOnFailureListener(error -> {
            if (closed || id != request) return;
            callback.accept(error instanceof FirebaseAuthInvalidCredentialsException
                    ? Result.WRONG_CODE : failure(error));
        });
    }

    public void register(String email, String password, UserRole role, Set<SignupTerm> choices, Callback callback) {
        FirebaseUser user = pending;
        if (closed || user == null || !current(user) || !destination.equals(user.getPhoneNumber())
                || !SignupTerm.requiredAccepted(choices)
                || (role != UserRole.PATIENT && role != UserRole.GUARDIAN && role != UserRole.MANAGER)) {
            callback.accept(Result.FAILED);
            return;
        }
        Map<String, Object> profile = signupProfile(user, email, UserProfileSanitizer.normalizePhone(user.getPhoneNumber()),
                role, choices, "local-preview-1");

        // 연결 요청이 시작되면 화면 종료 시의 임시 계정 정리 대상에서 제외한다.
        pending = null;
        user.linkWithCredential(EmailAuthProvider.getCredential(email, password))
                .addOnSuccessListener(linked -> {
                    if (!current(user) || linked.getUser() == null
                            || !user.getUid().equals(linked.getUser().getUid())) {
                        callback.accept(Result.FAILED);
                        return;
                    }
                    db.collection("users").document(user.getUid()).set(profile)
                            .addOnFailureListener(error -> {
                                discard(user);
                                callback.accept(Result.FAILED);
                            })
                            .addOnSuccessListener(ignored -> user.sendEmailVerification().addOnCompleteListener(mail -> {
                                if (current(user)) auth.signOut();
                                callback.accept(mail.isSuccessful() ? Result.CREATED : Result.MAIL_FAILED);
                            }));
                }).addOnFailureListener(error -> {
                    if (closed) discard(user);
                    else pending = user;
                    callback.accept(error instanceof FirebaseAuthUserCollisionException
                            ? Result.EMAIL_USED : failure(error));
                });
    }

    public interface PreviewRegistrationCallback { void accept(Result result, String createdUid); }

    public static void registerPreview(String phone, String email, String password, UserRole role,
                                       Set<SignupTerm> choices, PreviewRegistrationCallback callback) {
        if (!BuildConfig.INTEGRATED_PREVIEW || !BuildConfig.DEBUG || !phone.matches("010[0-9]{8}")
                || !SignupTerm.requiredAccepted(choices)
                || (role != UserRole.PATIENT && role != UserRole.GUARDIAN && role != UserRole.MANAGER)) {
            callback.accept(Result.FAILED, null);
            return;
        }
        FirebaseApp app = FirebaseApp.getInstance();
        FirebaseAuth client = FirebaseAuth.getInstance(app);
        if (!"bodeul-dev".equals(app.getOptions().getProjectId()) || client.getCurrentUser() != null) {
            callback.accept(Result.FAILED, null);
            return;
        }
        var selected = java.util.EnumSet.copyOf(choices);
        client.setLanguageCode("ko");
        client.createUserWithEmailAndPassword(email, password).addOnSuccessListener(created -> {
            FirebaseUser user = created.getUser();
            if (user == null || !isCurrent(client, user)) {
                callback.accept(Result.FAILED, null);
                return;
            }
            // 연락처는 본인 인증 정보가 아니다. 이메일 인증을 마친 뒤 이름을 따로 입력한다.
            var profile = signupProfile(user, email, phone, role, selected, "dev-preview-1");
            FirebaseFirestore.getInstance(app).collection("users").document(user.getUid()).set(profile)
                    .addOnFailureListener(error -> {
                        if (isCurrent(client, user)) {
                            user.delete().addOnCompleteListener(ignored -> {
                                if (isCurrent(client, user)) client.signOut();
                                callback.accept(Result.FAILED, null);
                            });
                        } else callback.accept(Result.FAILED, null);
                    }).addOnSuccessListener(ignored -> {
                        if (!isCurrent(client, user)) {
                            callback.accept(Result.FAILED, null);
                            return;
                        }
                        user.sendEmailVerification().addOnCompleteListener(mail -> {
                            if (isCurrent(client, user)) client.signOut();
                            callback.accept(mail.isSuccessful() ? Result.CREATED : Result.MAIL_FAILED, user.getUid());
                        });
                    });
        }).addOnFailureListener(error -> callback.accept(error instanceof FirebaseAuthUserCollisionException
                ? Result.EMAIL_USED : failure(error), null));
    }

    private static boolean isCurrent(FirebaseAuth client, FirebaseUser user) {
        FirebaseUser current = client.getCurrentUser();
        return current != null && current.getUid().equals(user.getUid());
    }

    private static Map<String, Object> signupProfile(FirebaseUser user, String email, String phone, UserRole role,
                                                      Set<SignupTerm> choices, String version) {
        Map<String, Object> terms = new HashMap<>();
        for (SignupTerm term : SignupTerm.values()) terms.put(term.key, choices.contains(term));
        terms.put("version", version);
        terms.put("recordedAt", FieldValue.serverTimestamp());

        Map<String, Object> profile = new HashMap<>();
        profile.put("name", "");
        profile.put("phone", phone);
        profile.put("email", email);
        profile.put("role", role.name());
        profile.put("provider", "EMAIL");
        profile.put("providerUserId", user.getUid());
        profile.put("signupConsent", terms);
        return profile;
    }

    private boolean current(FirebaseUser user) {
        return auth.getCurrentUser() != null && auth.getCurrentUser().getUid().equals(user.getUid());
    }

    private static Result failure(Exception error) {
        return error instanceof FirebaseTooManyRequestsException ? Result.LIMITED : Result.FAILED;
    }

    private void discard(FirebaseUser user) {
        if (current(user)) user.delete().addOnCompleteListener(task -> {
            if (current(user)) auth.signOut();
        });
    }

    public void reset() {
        request++;
        verificationId = null;
        resendToken = null;
        destination = null;
        if (pending != null) discard(pending);
        pending = null;
    }

    public void close() {
        closed = true;
        reset();
    }
}
