package com.example.bodeul.debug;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.*;

import android.content.Context;
import android.content.Intent;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.auth.LoginActivity;
import com.example.bodeul.ui.auth.QuickStartRoleActivity;
import com.example.bodeul.ui.auth.QuickStartRoleActivity.Provider;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class MemberEntryFigmaTest {
    private static ActivityScenario<LoginFigmaPreviewActivity> login() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        return ActivityScenario.launch(LoginActivity.createMemberIntent(context)
                .setClass(context, LoginFigmaPreviewActivity.class));
    }

    private static ActivityScenario<QuickStartPreviewActivity> quick(Provider provider) {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Intent intent = QuickStartRoleActivity.createIntent(context, provider)
                .setClass(context, QuickStartPreviewActivity.class);
        return ActivityScenario.launch(intent);
    }

    private static void tap(int id) {
        if (id == R.id.cardManagerType || id == R.id.cardPatientType || id == R.id.textSwitchMode
                || id == R.id.buttonSubmitAuth) {
            // 실기기에서 가입 유형 창 복원 애니메이션 중 첫 탭이 사라지지 않게 한다.
            try {
                InstrumentationRegistry.getInstrumentation().getUiAutomation().waitForIdle(400, 5000);
            } catch (java.util.concurrent.TimeoutException error) {
                throw new AssertionError("가입 화면 전환이 끝나지 않았습니다.", error);
            }
        }
        onView(withId(id)).perform(scrollTo(), click());
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    private static void credentials() {
        onView(withId(R.id.inputEmail)).perform(scrollTo(), replaceText("entry@example.invalid"));
        onView(withId(R.id.inputPassword)).perform(scrollTo(), replaceText("synthetic-password"), closeSoftKeyboard());
    }

    private static void register() {
        onView(withId(R.id.inputName)).perform(scrollTo(), replaceText("합성 회원"));
        onView(withId(R.id.inputPhone)).perform(scrollTo(), replaceText("01012345678"), closeSoftKeyboard());
        credentials();
        tap(R.id.buttonSubmitAuth);
    }

    @Test public void cancelledSignupKeepsLoginAndFailedManagerCanRetryAsAnotherRole() {
        try (ActivityScenario<LoginFigmaPreviewActivity> scenario = login()) {
            credentials();
            tap(R.id.textSwitchMode);
            onView(withId(R.id.buttonRegistrationClose)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.inputEmail)).check(matches(withText("entry@example.invalid")));
            onView(withId(R.id.inputPassword)).check(matches(withText("synthetic-password")));
            tap(R.id.buttonSubmitAuth);
            onView(withText(android.R.string.cancel)).inRoot(isDialog()).perform(click());
            scenario.onActivity(a -> assertEquals(0, a.repository.calls));
            tap(R.id.buttonSubmitAuth);
            onView(withText(R.string.login_role_manager)).inRoot(isDialog()).perform(click());
            scenario.onActivity(a -> {
                assertEquals(UserRole.MANAGER, a.repository.role);
                a.repository.fail();
            });
            tap(R.id.buttonSubmitAuth);
            onView(withText(R.string.login_role_guardian)).inRoot(isDialog()).perform(click());
            scenario.onActivity(a -> {
                assertEquals(UserRole.GUARDIAN, a.repository.role);
                assertEquals(2, a.repository.calls);
                assertEquals("email", a.repository.action);
                a.repository.fail();
            });
            tap(R.id.buttonSubmitAuth);
            onView(withText(R.string.login_role_patient)).inRoot(isDialog()).perform(click());
            scenario.onActivity(a -> assertEquals(UserRole.PATIENT, a.repository.role));
        }
    }

    @Test public void sheetAndManagerRegistrationSurviveRecreationAndRetainEmailVerification() {
        try (ActivityScenario<LoginFigmaPreviewActivity> scenario = login()) {
            tap(R.id.textSwitchMode);
            scenario.recreate();
            onView(withId(R.id.entryTypeTitle)).inRoot(isDialog()).check(matches(withText(R.string.entry_welcome)));
            tap(R.id.cardManagerType);
            scenario.recreate();
            onView(withId(R.id.roleChipGroup)).check(matches(withEffectiveVisibility(Visibility.GONE)));
            register();
            scenario.onActivity(a -> {
                assertEquals("register", a.repository.action);
                assertEquals(UserRole.MANAGER, a.repository.role);
                a.repository.succeed();
                assertTrue(a.repository.signedOut);
                assertNull(a.authenticatedUser);
            });
            onView(withId(R.id.inputPassword)).check(matches(withText("")));
            onView(withId(R.id.textResendVerification)).perform(scrollTo()).check(matches(not(isEnabled())));
        }
    }

    @Test public void switchingFromManagerSignupToClientDoesNotReuseManagerRole() {
        try (ActivityScenario<LoginFigmaPreviewActivity> scenario = login()) {
            tap(R.id.textSwitchMode);
            tap(R.id.cardManagerType);
            tap(R.id.textSwitchMode);
            tap(R.id.textSwitchMode);
            tap(R.id.cardPatientType);
            onView(withId(R.id.chipRolePatient)).check(matches(isChecked()));
            tap(R.id.chipRoleGuardian);
            scenario.recreate();
            onView(withId(R.id.chipRoleGuardian)).check(matches(isChecked()));
            register();
            scenario.onActivity(a -> {
                assertEquals("register", a.repository.action);
                assertEquals(UserRole.GUARDIAN, a.repository.role);
            });
        }
    }

    @Test public void kakaoRequiresExplicitClientRoleAndSupportsRetry() {
        try (ActivityScenario<QuickStartPreviewActivity> scenario = quick(Provider.KAKAO)) {
            tap(R.id.cardPatientType);
            onView(withText(android.R.string.cancel)).inRoot(isDialog()).perform(click());
            scenario.onActivity(a -> assertEquals(0, a.repository.calls));
            tap(R.id.cardPatientType);
            onView(withText(R.string.login_role_guardian)).inRoot(isDialog()).perform(click());
            scenario.onActivity(a -> {
                assertEquals("kakao", a.repository.action);
                assertEquals(UserRole.GUARDIAN, a.repository.role);
                a.repository.fail();
            });
            tap(R.id.cardPatientType);
            onView(withText(R.string.login_role_patient)).inRoot(isDialog()).perform(click());
            scenario.onActivity(a -> {
                assertEquals(2, a.repository.calls);
                assertEquals(UserRole.PATIENT, a.repository.role);
                a.repository.succeed();
                assertEquals(UserRole.PATIENT, a.authenticatedUser.getRole());
            });
        }
    }

    @Test public void googleRunsOnceEvenWhenReturningToRecreatedScreen() {
        try (ActivityScenario<QuickStartPreviewActivity> scenario = quick(Provider.GOOGLE)) {
            tap(R.id.cardManagerType);
            scenario.onActivity(a -> {
                a.findViewById(R.id.cardManagerType).performClick();
                assertEquals(1, a.repository.calls);
                assertEquals("google", a.repository.action);
                assertEquals(UserRole.MANAGER, a.repository.role);
            });
            LoginFigmaPreviewActivity.RecordingAuthRepository[] original =
                    new LoginFigmaPreviewActivity.RecordingAuthRepository[1];
            scenario.onActivity(a -> original[0] = a.repository);
            scenario.recreate();
            onView(withId(R.id.cardPatientType)).check(matches(not(isEnabled())));
            scenario.onActivity(a -> {
                assertEquals(0, a.repository.calls);
                original[0].succeed();
                assertEquals(UserRole.MANAGER, a.authenticatedUser.getRole());
            });
        }
    }
}
