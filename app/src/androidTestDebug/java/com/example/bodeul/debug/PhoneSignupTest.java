package com.example.bodeul.debug;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.RootMatchers.withDecorView;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.provider.MediaStore;
import android.os.SystemClock;
import android.view.View;

import androidx.test.core.app.ActivityScenario;
import androidx.core.content.FileProvider;
import androidx.test.espresso.NoMatchingViewException;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.auth.LoginActivity;
import com.example.bodeul.ui.auth.PhoneSignupActivity;

import org.hamcrest.Matcher;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.Scanner;
import java.util.UUID;

@RunWith(AndroidJUnit4.class)
public class PhoneSignupTest {
    @Before public void requireEmulatorBuild() {
        org.junit.Assume.assumeTrue(BuildConfig.PHONE_SIGNUP_EMULATOR);
    }

    private ActivityScenario<LoginActivity> open(boolean manager) {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        ActivityScenario<LoginActivity> scenario = ActivityScenario.launch(LoginActivity.createMemberIntent(context));
        onView(withId(R.id.textSwitchMode)).perform(scrollTo(), click());
        onView(withId(manager ? R.id.cardManagerType : R.id.cardPatientType)).inRoot(isDialog())
                .perform(scrollTo(), click());
        if (!manager) onView(withText(R.string.login_role_guardian)).inRoot(isDialog()).perform(click());
        onView(withText(R.string.signup_phone_title)).check(matches(isDisplayed()));
        return scenario;
    }

    private void type(int field, String value) {
        onView(withId(field)).perform(scrollTo(), replaceText(value), closeSoftKeyboard());
    }

    private void next() {
        onView(withId(R.id.signupNext)).perform(scrollTo(), click());
    }

    private void waitForText(int text) {
        // 약관 시트에서 완료 시트로 전환하는 동안 이전 창을 붙잡지 않는다.
        Matcher<View> visible = allOf(withText(text), withEffectiveVisibility(Visibility.VISIBLE));
        onView(visible).inRoot(withDecorView(hasDescendant(visible)))
                .check(matches(withEffectiveVisibility(Visibility.VISIBLE)));
    }

    private void await(Matcher<View> target, Matcher<View> expected, long timeout) {
        long end = SystemClock.elapsedRealtime() + timeout;
        do {
            try {
                onView(target).check(matches(expected));
                return;
            } catch (NoMatchingViewException | AssertionError retry) {
                SystemClock.sleep(200);
            }
        } while (SystemClock.elapsedRealtime() < end);
        onView(target).check(matches(expected));
    }

    private static String code(String phone) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL("http://127.0.0.1:9909/emulator/v1/"
                + "projects/demo-bodeul-signup/verificationCodes").openConnection();
        conn.setConnectTimeout(3000);
        conn.setReadTimeout(3000);
        try (InputStream input = conn.getInputStream(); Scanner scanner = new Scanner(input, "UTF-8")) {
            JSONArray entries = new JSONObject(scanner.useDelimiter("\\A").next()).getJSONArray("verificationCodes");
            for (int i = entries.length() - 1; i >= 0; i--) {
                JSONObject entry = entries.getJSONObject(i);
                if (entry.getString("phoneNumber").equals("+82" + phone.substring(1))) {
                    return entry.getString(entry.has("sessionCode") ? "sessionCode" : "code");
                }
            }
            throw new AssertionError("로컬 인증번호 발급 내역이 없습니다.");
        } finally {
            conn.disconnect();
        }
    }

    @Test public void numberValidationAndManagerBack() {
        try (ActivityScenario<LoginActivity> ignored = open(true)) {
            type(R.id.signupInput, "02-1234-5678");
            next();
            onView(withText(R.string.signup_phone_error)).check(matches(isDisplayed()));
            onView(withId(R.id.signupBack)).perform(click());
            onView(withId(R.id.textSwitchMode)).check(matches(isDisplayed()));
        }
    }

    private String newPhone() {
        return String.format(Locale.ROOT, "01000%06d", Math.abs(System.nanoTime() % 1000000));
    }

    private void requestCode(String phone) {
        type(R.id.signupInput, phone);
        next();
        onView(withText(R.string.signup_send)).inRoot(isDialog()).perform(click());
        waitForText(R.string.signup_code_help);
    }

    private void enterCredentials(String email, String password) {
        type(R.id.signupInput, email);
        next();
        type(R.id.signupInput, password);
        type(R.id.signupRepeat, password);
        next();
    }

    private void acceptAndRegister() {
        onView(withId(R.id.signupAll)).inRoot(isDialog()).perform(scrollTo(), click());
        onView(withId(R.id.signupSubmit)).inRoot(isDialog()).perform(click());
    }

    private void selectSource(int button, String action, Intent result) {
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        Instrumentation.ActivityMonitor monitor = new Instrumentation.ActivityMonitor() {
            @Override public Instrumentation.ActivityResult onStartActivity(Intent intent) {
                if (!action.equals(intent.getAction())) return null;
                return new Instrumentation.ActivityResult(
                        result == null ? Activity.RESULT_CANCELED : Activity.RESULT_OK, result);
            }
        };
        inst.addMonitor(monitor);
        try {
            onView(withId(button)).inRoot(isDialog()).perform(click());
        } finally {
            inst.removeMonitor(monitor);
        }
    }

    private void takeSample() {
        Bitmap sample = Bitmap.createBitmap(80, 120, Bitmap.Config.ARGB_8888);
        sample.eraseColor(0xff1477ad);
        selectSource(R.id.signupCamera, MediaStore.ACTION_IMAGE_CAPTURE, new Intent().putExtra("data", sample));
    }

    private void openProofPicker() {
        onView(withId(R.id.signupProofPicker)).perform(scrollTo(), click());
        onView(withText(R.string.qualification_notice_demo)).inRoot(isDialog()).perform(scrollTo());
        onView(withId(R.id.qualificationNoticeConfirm)).inRoot(isDialog()).perform(click());
    }

    private void managerImages() throws Exception {
        onView(withText(R.string.manager_signup_photo_title)).check(matches(isDisplayed()));
        onView(withId(R.id.signupNext)).check(matches(not(isEnabled())));
        capture("portrait");
        onView(withId(R.id.signupPortrait)).perform(scrollTo(), click());
        onView(withId(R.id.signupFiles)).inRoot(isDialog()).check(matches(not(isDisplayed())));
        capture("sources");
        takeSample();
        onView(withId(R.id.signupPortrait)).check(matches(withContentDescription(R.string.manager_signup_photo_change)));
        next();
        onView(withId(R.id.signupNext)).check(matches(not(isEnabled())));
        capture("proof");
        openProofPicker();
        selectSource(R.id.signupFiles, Intent.ACTION_OPEN_DOCUMENT, null);
        onView(withId(R.id.signupNext)).check(matches(not(isEnabled())));

        Context ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File dir = new File(ctx.getCacheDir(), "companion-chat-attachments");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        File temp = File.createTempFile("signup-", ".png", dir);
        try {
            Uri uri = FileProvider.getUriForFile(ctx, ctx.getPackageName() + ".fileprovider", temp);
            openProofPicker();
            selectSource(R.id.signupFiles, Intent.ACTION_OPEN_DOCUMENT, new Intent().setData(uri));
            await(withId(R.id.signupError), withText(R.string.manager_signup_image_error), 5000);
            onView(withId(R.id.signupNext)).check(matches(not(isEnabled())));
            Bitmap sample = Bitmap.createBitmap(1800, 1200, Bitmap.Config.ARGB_8888);
            sample.eraseColor(0xff568285);
            try (FileOutputStream stream = new FileOutputStream(temp)) {
                assertTrue(sample.compress(Bitmap.CompressFormat.PNG, 100, stream));
            }
            openProofPicker();
            selectSource(R.id.signupFiles, Intent.ACTION_OPEN_DOCUMENT, new Intent().setData(uri));
            await(withId(R.id.signupNext), isEnabled(), 5000);
            onView(withId(R.id.signupProofPicker)).check(matches(withText(R.string.final_documents_replace)));
            onView(withId(R.id.signupProof)).check((view, error) -> {
                if (error != null) throw error;
                View button = view.getRootView().findViewById(R.id.signupProofPicker);
                assertEquals(button.getWidth(), view.getWidth());
                assertEquals(button.getHeight(), view.getHeight());
            });
            capture("ready");
            openProofPicker();
            selectSource(R.id.signupCamera, MediaStore.ACTION_IMAGE_CAPTURE, null);
            onView(withId(R.id.signupNext)).check(matches(isEnabled()));
            onView(withId(R.id.signupBack)).perform(click());
            onView(withId(R.id.signupPortrait)).check(matches(withContentDescription(R.string.manager_signup_photo_change)));
            next();
            next();
            onView(withId(R.id.signupClose)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.signupProofPicker)).check(matches(withText(R.string.final_documents_replace)));
            next();
        } finally {
            assertTrue(temp.delete());
        }
    }

    private static void capture(String name) throws Exception {
        String prefix = InstrumentationRegistry.getArguments().getString("captureSignup");
        if (prefix == null) return;
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        inst.waitForIdleSync();
        inst.getUiAutomation().waitForIdle(250, 5000);
        Bitmap bitmap = inst.getUiAutomation().takeScreenshot();
        File dir = new File(inst.getTargetContext().getFilesDir(), "signup-captures");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(dir, prefix + "-" + name + ".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
        } finally {
            bitmap.recycle();
        }
    }

    @Test public void managerKeepsPreviewsButNotPasswordOnRecreation() throws Exception {
        Context ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String phone = newPhone();
        try (ActivityScenario<PhoneSignupActivity> signup = ActivityScenario.launch(
                PhoneSignupActivity.intent(ctx, UserRole.MANAGER))) {
            requestCode(phone);
            type(R.id.signupInput, code(phone));
            next();
            waitForText(R.string.signup_email_title);
            enterCredentials(UUID.randomUUID() + "@example.invalid", UUID.randomUUID().toString());
            onView(withId(R.id.signupPortrait)).perform(scrollTo(), click());
            takeSample();
            next();
            openProofPicker();
            takeSample();
            signup.recreate();
            onView(withId(R.id.signupProofPicker)).check(matches(withText(R.string.final_documents_replace)));
            next();
            onView(withId(R.id.signupInput)).check(matches(withText("")));
            onView(withId(R.id.signupRepeat)).check(matches(withText("")));
            onView(withText(R.string.manager_signup_password_again)).check(matches(withEffectiveVisibility(Visibility.VISIBLE)));
            String replacement = UUID.randomUUID().toString();
            type(R.id.signupInput, replacement);
            type(R.id.signupRepeat, replacement);
            next();
            onView(withId(R.id.signupNext)).check(matches(isEnabled()));
            next();
            next();
            onView(withId(R.id.signupSubmit)).inRoot(isDialog()).check(matches(not(isEnabled())));
            onView(withId(R.id.signupClose)).inRoot(isDialog()).perform(click());
            for (int i = 0; i < 3; i++) onView(withId(R.id.signupBack)).perform(click());
            enterCredentials(UUID.randomUUID() + "@example.invalid", replacement);
            onView(withId(R.id.signupNext)).check(matches(not(isEnabled())));
        }
    }

    @Test public void sameNumberAndSameEmailNeverChangeAnExistingMember() throws Exception {
        String phone = newPhone();
        String email = UUID.randomUUID() + "@example.invalid";
        String password = UUID.randomUUID().toString();
        try (ActivityScenario<LoginActivity> ignored = open(true)) {
            requestCode(phone);
            type(R.id.signupInput, code(phone));
            next();
            waitForText(R.string.signup_email_title);
            enterCredentials(email, password);
            managerImages();
            acceptAndRegister();
            waitForText(R.string.signup_welcome);
            onView(withText(R.string.signup_confirm)).inRoot(isDialog()).perform(click());
        }
        try (ActivityScenario<LoginActivity> ignored = open(false)) {
            requestCode(phone);
            type(R.id.signupInput, code(phone));
            next();
            waitForText(R.string.signup_phone_used);
            onView(withId(R.id.signupBack)).perform(click());
        }
        try (ActivityScenario<LoginActivity> ignored = open(false)) {
            String second = newPhone();
            requestCode(second);
            type(R.id.signupInput, code(second));
            next();
            waitForText(R.string.signup_email_title);
            enterCredentials(email, password);
            acceptAndRegister();
            waitForText(R.string.signup_email_used);
            enterCredentials(UUID.randomUUID() + "@example.invalid", password);
            acceptAndRegister();
            waitForText(R.string.signup_welcome);
            onView(withText(R.string.signup_confirm)).inRoot(isDialog()).perform(click());
        }
    }

    @Test public void rotationDoesNotResetTimerAndResendReplacesCode() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String phone = newPhone();
        try (ActivityScenario<PhoneSignupActivity> signup = ActivityScenario.launch(
                PhoneSignupActivity.intent(context, UserRole.PATIENT))) {
            requestCode(phone);
            String previous = code(phone);
            onView(withId(R.id.signupRetry)).check(matches(not(isEnabled())));
            type(R.id.signupInput, "123");
            onView(withId(R.id.signupNext)).check(matches(not(isEnabled())));
            await(withId(R.id.signupTimer), withText(startsWith("02:")), 4000);
            signup.recreate();
            onView(withId(R.id.signupInput)).check(matches(withText("")));
            onView(withId(R.id.signupTimer)).check(matches(not(withText("03:00"))));
            await(withId(R.id.signupRetry), isEnabled(), 35000);
            onView(withId(R.id.signupRetry)).perform(scrollTo(), click());
            await(withId(R.id.signupInput), isEnabled(), 10000);
            onView(withId(R.id.signupRetry)).check(matches(not(isEnabled())));
            String current = code(phone);
            if (!previous.equals(current)) {
                type(R.id.signupInput, previous);
                next();
                waitForText(R.string.signup_code_error);
            }
            type(R.id.signupInput, current);
            next();
            waitForText(R.string.signup_email_title);
            onView(withId(R.id.signupBack)).perform(click());
            onView(withText(R.string.signup_phone_title)).check(matches(isDisplayed()));
        }
    }

    @Test public void expiresEvenWhenCorrectCodeIsAlreadyInField() throws Exception {
        String phone = newPhone();
        try (ActivityScenario<LoginActivity> ignored = open(false)) {
            requestCode(phone);
            type(R.id.signupInput, code(phone));
            onView(withId(R.id.signupNext)).check(matches(isEnabled()));
            SystemClock.sleep(180000);
            waitForText(R.string.signup_code_expired);
            onView(withId(R.id.signupNext)).check(matches(not(isEnabled())));
            onView(withId(R.id.signupRetry)).check(matches(isEnabled()));
            onView(withId(R.id.signupBack)).perform(click());
            onView(withId(R.id.signupBack)).perform(click());
        }
    }

    @Test public void guardianThroughLocalAuthAndFirestore() throws Exception {
        String phone = newPhone();
        String password = UUID.randomUUID().toString();
        try (ActivityScenario<LoginActivity> ignored = open(false)) {
            requestCode(phone);
            String good = code(phone);
            type(R.id.signupInput, "000000".equals(good) ? "111111" : "000000");
            next();
            waitForText(R.string.signup_code_error);
            type(R.id.signupInput, good);
            next();
            waitForText(R.string.signup_email_title);
            type(R.id.signupInput, "not-an-email");
            next();
            onView(withText(R.string.signup_email_error)).check(matches(isDisplayed()));
            type(R.id.signupInput, UUID.randomUUID() + "@example.invalid");
            next();
            type(R.id.signupInput, password);
            type(R.id.signupRepeat, "mismatch");
            next();
            onView(withText(R.string.signup_password_error)).check(matches(isDisplayed()));
            type(R.id.signupRepeat, password);
            next();
            onView(withId(R.id.signupSubmit)).inRoot(isDialog()).check(matches(not(isEnabled())));
            onView(withId(R.id.signupAll)).inRoot(isDialog()).perform(scrollTo(), click());
            Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
            String detail = context.getString(R.string.signup_details, context.getString(R.string.signup_location));
            onView(withContentDescription(detail)).inRoot(isDialog()).perform(scrollTo(), click());
            // 약관 목록과 상세가 모두 Dialog라서 상세 원문을 가진 창으로 범위를 좁힌다.
            String locationDetails = context.getString(R.string.preview_term_detail,
                    context.getString(R.string.preview_location_body));
            Matcher<View> details = hasDescendant(withText(locationDetails));
            onView(withText(locationDetails)).inRoot(withDecorView(details))
                    .check(matches(isDisplayed()));
            onView(withText(R.string.signup_confirm)).inRoot(withDecorView(details)).perform(click());
            onView(withId(R.id.signupAll)).inRoot(isDialog()).check(matches(isChecked()));
            onView(withId(R.id.signupSubmit)).inRoot(isDialog()).check(matches(isEnabled()));
            onView(withId(R.id.signupAll)).inRoot(isDialog()).perform(scrollTo(), click());
            for (int label : new int[]{R.string.signup_privacy, R.string.signup_terms,
                    R.string.signup_sensitive, R.string.signup_location}) {
                String title = InstrumentationRegistry.getInstrumentation().getTargetContext().getString(label);
                onView(allOf(withId(R.id.signupChoice), withText(endsWith(title)))).inRoot(isDialog())
                        .perform(scrollTo(), click());
            }
            onView(withId(R.id.signupAll)).inRoot(isDialog()).check(matches(not(isChecked())));
            onView(withId(R.id.signupSubmit)).inRoot(isDialog()).perform(click());
            waitForText(R.string.signup_welcome);
            onView(withText(R.string.signup_confirm)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.textSwitchMode)).check(matches(isDisplayed()));
        }
    }
}
