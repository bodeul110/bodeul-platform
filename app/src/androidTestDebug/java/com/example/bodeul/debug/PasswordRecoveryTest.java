package com.example.bodeul.debug;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.*;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.View;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.data.firebase.FirebasePhoneSignup;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException;
import com.google.firebase.auth.FirebaseUser;

import org.hamcrest.Matcher;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

@RunWith(AndroidJUnit4.class)
public final class PasswordRecoveryTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    private void type(int id, String input) {
        onView(withId(id)).perform(scrollTo(), replaceText(input), closeSoftKeyboard());
    }

    private void tap(int id) {
        onView(withId(id)).perform(scrollTo(), click());
    }

    private void await(int id, Matcher<View> state, int seconds) {
        long end = SystemClock.elapsedRealtime() + seconds * 1000L;
        do {
            try {
                onView(withId(id)).check(matches(state));
                return;
            } catch (AssertionError pending) {
                SystemClock.sleep(180);
            }
        } while (SystemClock.elapsedRealtime() < end);
        onView(withId(id)).check(matches(state));
    }

    @Test public void linkCooldownSurvivesRotationAndEditingInvalidatesNotice() throws Exception {
        try (ActivityScenario<RecoveryPreviewActivity> scenario = ActivityScenario.launch(RecoveryPreviewActivity.class)) {
            capture("email");
            type(R.id.recoveryEmail, "sample@example.invalid");
            tap(R.id.recoverySend);
            scenario.recreate();
            onView(withId(R.id.recoverySend)).check(matches(not(isEnabled())));
            onView(withId(R.id.recoveryHelp)).check(matches(withText(R.string.recovery_link)));
            onView(withId(R.id.recoveryNext)).perform(scrollTo()).check(matches(isDisplayed()));
            capture("link");
            type(R.id.recoveryEmail, "new@example.invalid");
            onView(withId(R.id.recoveryHelp)).check(matches(withEffectiveVisibility(Visibility.GONE)));
            onView(withId(R.id.recoveryNext)).check(matches(withEffectiveVisibility(Visibility.GONE)));
        }
    }

    private String inbox(String address) throws Exception {
        Request request = new Request.Builder().url("http://127.0.0.1:9910/test-inbox")
                .post(RequestBody.create(new JSONObject().put("email", address).toString(),
                        MediaType.get("application/json"))).build();
        try (Response response = new OkHttpClient().newCall(request).execute()) {
            assertTrue(response.isSuccessful());
            String digits = new JSONObject(response.body().string()).getString("digits");
            assertTrue(digits.matches("[0-9]{6}"));
            return digits;
        }
    }

    @Test public void localResetReplacesPasswordForSameUidWithoutSigningIn() throws Exception {
        org.junit.Assume.assumeTrue(BuildConfig.PHONE_SIGNUP_EMULATOR);
        String email = UUID.randomUUID() + "@example.invalid";
        String before = UUID.randomUUID().toString();
        String after = UUID.randomUUID().toString();
        FirebasePhoneSignup.local(context).close();
        FirebaseAuth auth = FirebaseAuth.getInstance(FirebaseApp.getInstance("demo-bodeul-signup"));
        FirebaseUser user = Tasks.await(auth.createUserWithEmailAndPassword(email, before), 15, TimeUnit.SECONDS).getUser();
        assertNotNull(user);
        String uid = user.getUid();
        auth.signOut();
        try (ActivityScenario<LocalRecoveryActivity> scenario = ActivityScenario.launchActivityForResult(
                new Intent(context, LocalRecoveryActivity.class))) {
            type(R.id.recoveryEmail, "sample@example.org");
            tap(R.id.recoverySend);
            onView(withId(R.id.recoveryError)).check(matches(withText(R.string.recovery_local_only)));
            type(R.id.recoveryEmail, email);
            tap(R.id.recoverySend);
            await(R.id.recoveryChallenge, withEffectiveVisibility(Visibility.VISIBLE), 16);
            String first = inbox(email);
            type(R.id.recoveryCode, "12");
            onView(withId(R.id.recoveryNext)).check(matches(not(isEnabled())));
            scenario.recreate();
            onView(withId(R.id.recoveryCode)).check(matches(withText("")));
            onView(withId(R.id.recoverySend)).check(matches(not(isEnabled())));
            await(R.id.recoverySend, isEnabled(), 34);
            tap(R.id.recoverySend);
            await(R.id.recoveryCode, isEnabled(), 16);
            capture("sent");
            String second = inbox(email);
            assertFalse(first.equals(second));
            type(R.id.recoveryCode, first);
            tap(R.id.recoveryNext);
            await(R.id.recoveryError, withText(R.string.signup_code_error), 16);
            type(R.id.recoveryCode, second);
            tap(R.id.recoveryNext);
            await(R.id.recoveryPassword, withEffectiveVisibility(Visibility.VISIBLE), 16);
            capture("password");
            type(R.id.recoveryPassword, "short");
            type(R.id.recoveryRepeat, "short");
            tap(R.id.recoveryNext);
            onView(withId(R.id.recoveryError)).check(matches(withText(R.string.signup_password_hint)));
            type(R.id.recoveryPassword, after);
            type(R.id.recoveryRepeat, "mismatch");
            tap(R.id.recoveryNext);
            onView(withId(R.id.recoveryError)).check(matches(withText(R.string.signup_password_error)));
            scenario.recreate();
            onView(withId(R.id.recoveryPassword)).check(matches(withText("")));
            onView(withId(R.id.recoveryRepeat)).check(matches(withText("")));
            type(R.id.recoveryPassword, after);
            type(R.id.recoveryRepeat, after);
            tap(R.id.recoveryNext);
            assertEquals(android.app.Activity.RESULT_OK, scenario.getResult().getResultCode());
        }
        assertNull(auth.getCurrentUser());
        try {
            Tasks.await(auth.signInWithEmailAndPassword(email, before), 10, TimeUnit.SECONDS);
            fail("변경 전 비밀번호가 여전히 유효합니다.");
        } catch (ExecutionException rejected) {
            assertTrue(rejected.getCause() instanceof FirebaseAuthInvalidCredentialsException);
        }
        FirebaseUser signed = Tasks.await(auth.signInWithEmailAndPassword(email, after), 10, TimeUnit.SECONDS).getUser();
        assertNotNull(signed);
        assertEquals(uid, signed.getUid());
        Tasks.await(signed.delete(), 10, TimeUnit.SECONDS);
        auth.signOut();
    }

    private void capture(String name) throws Exception {
        String prefix = InstrumentationRegistry.getArguments().getString("captureRecovery");
        if (prefix == null) return;
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        inst.waitForIdleSync();
        inst.getUiAutomation().waitForIdle(250, 5000);
        Bitmap bitmap = inst.getUiAutomation().takeScreenshot();
        File dir = new File(context.getFilesDir(), "recovery-captures");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(dir, prefix + "-" + name + ".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
        } finally {
            bitmap.recycle();
        }
    }
}
