package com.example.bodeul.debug;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.closeSoftKeyboard;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.isEnabled;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.*;

import android.content.Context;
import android.content.Intent;
import android.widget.LinearLayout;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.bodeul.R;
import com.example.bodeul.data.AuthRepository;
import com.example.bodeul.data.ManagerRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.ManagerPublicProfile;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.manager.ManagerHistoryActivity;
import com.example.bodeul.ui.profile.ProfileInfoActivity;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Proxy;
import java.util.List;
import com.example.bodeul.data.ManagerSignupDrafts;

/** 합성 계정으로 본인 진입, 소개글 저장, 계정 전환을 확인한다. */
@RunWith(AndroidJUnit4.class)
@SuppressWarnings("unchecked")
public class ManagerPublicProfileFigmaTest {
    private User user = new User("self", UserRole.MANAGER, "합성 담당", "test@example.invalid", "01000000000");
    private ManagerPublicProfile profile = new ManagerPublicProfile("합성 담당", "2026-05-03", "",
            "동행 경력 4년차 매니저입니다.\n누구보다 세심하고 꼼꼼한 동행을 약속드립니다.",
            List.of("병원 동행 매니저", "범죄 경력 회보서", "요양보호사 자격증", "간병사 자격증 (민간자격)", "치매교육 수료증"),
            36.5, 15, 5);
    private int reads, writes;
    private String readError;
    private String saved;
    private String savedPortrait;
    private RepositoryCallback<ManagerPublicProfile> saveResult;

    @Before public void setup() {
        ProfilePreviewDependencies.lastNavigation = null;
        ProfilePreviewDependencies.auth = (AuthRepository) Proxy.newProxyInstance(AuthRepository.class.getClassLoader(),
                new Class<?>[]{AuthRepository.class}, (proxy, method, args) -> {
                    if (method.getName().equals("loadOwnPhoto")) {
                        if (!user.getId().equals(args[0])) throw new AssertionError("다른 계정의 사진 요청");
                        ((RepositoryCallback<byte[]>) args[1]).onSuccess(null);
                        return null;
                    }
                    if (!method.getName().equals("getCurrentUser")) throw new AssertionError(method.getName());
                    ((RepositoryCallback<User>) args[0]).onSuccess(user);
                    return null;
                });
        BatchPreviewActivities.managers = (ManagerRepository) Proxy.newProxyInstance(ManagerRepository.class.getClassLoader(),
                new Class<?>[]{ManagerRepository.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "isManagerProfileEnabled": return true;
                        case "getOwnProfile":
                            assertEquals("self", args[0]);
                            reads++;
                            RepositoryCallback<ManagerPublicProfile> callback = (RepositoryCallback<ManagerPublicProfile>) args[1];
                            if (readError != null) callback.onError(readError); else callback.onSuccess(profile);
                            return null;
                        case "savePublicPortrait":
                        case "saveIntroduction":
                            assertEquals("self", args[0]);
                            assertEquals(profile.version(), ((Number) args[2]).longValue());
                            writes++;
                            saved = (String) args[1];
                            if (args.length == 5) savedPortrait = (String) args[3];
                            saveResult = (RepositoryCallback<ManagerPublicProfile>) args[args.length - 1];
                            return null;
                        default: throw new AssertionError(method.getName());
                    }
                });
    }

    @After public void clean() {
        ProfilePreviewDependencies.auth = null;
        ProfilePreviewDependencies.lastNavigation = null;
        BatchPreviewActivities.managers = null;
    }

    @Test public void ownProfileShowsHistoryAndTemperatureAndRetry() {
        readError = "합성 오류";
        try (var scenario = home()) {
            onView(withId(R.id.profileIdentity)).perform(click());
            onView(withId(android.R.id.message)).check(matches(withText(
                    org.hamcrest.Matchers.containsString("test@example.invalid"))));
            onView(withId(android.R.id.button1)).perform(click());
            BookingWindow.awaitInputReady(scenario, R.id.buttonProfileView);
            onView(withId(R.id.buttonProfileView)).perform(click());
            onView(withId(R.id.publicManagerFailure)).check(matches(isDisplayed()));
            readError = null;
            onView(withId(R.id.retryPublicManager)).perform(click());
            onView(withId(R.id.publicManagerName)).check(matches(withText("합성 담당 매니저")));
            onView(withId(R.id.publicManagerCompleted)).check(matches(withText("15회")));
            onView(withId(R.id.publicManagerTemperature)).check(matches(withText(context().getString(
                    R.string.public_manager_temperature, 36.5))));
            onView(withId(R.id.publicManagerGauge)).check((view, error) -> assertEquals(
                    0.7692f, ((LinearLayout.LayoutParams) view.getLayoutParams()).weight, 0.0001f));
            BookingStatusFigmaTest.capture("public-own");
            onView(withId(R.id.publicManagerTemperatureInfo)).perform(click());
            onView(withText(R.string.public_manager_temperature_title)).check(matches(isDisplayed()));
            onView(withId(R.id.publicTemperatureConfirm)).check(matches(withText("확인"))).perform(click());
            BookingWindow.awaitIdle();
            onView(withId(R.id.publicManagerHistory)).perform(click());
            assertEquals(ManagerHistoryActivity.class.getName(), target().getComponent().getClassName());
            assertEquals(com.example.bodeul.BuildConfig.INTEGRATED_PREVIEW ? 3 : 2, reads);
            assertEquals(0, writes);
        }
    }

    @Test public void nameHelpDoesNotSubmitOrDiscardTheManagersDraft() {
        try (var editor = edit()) {
            onView(withId(R.id.managerIntroInput)).perform(scrollTo(), replaceText("저장 전 소개"), closeSoftKeyboard());
            onView(withId(R.id.managerIntroName)).perform(scrollTo(), click());
            onView(withText(R.string.final_profile_name_verify)).check(matches(isDisplayed()));
            onView(withId(R.id.stepRecordBack)).perform(click());
            onView(withId(R.id.managerIntroInput)).check(matches(withText("저장 전 소개")));
            assertEquals(0, writes);
        }
    }

    @Test public void editCountsUnicodeProtectsRepeatSubmitAndReloadsAfterConflict() {
        try (var editor = edit()) {
            onView(withId(R.id.managerIntroInput)).check(matches(withText(profile.introduction())));
            onView(withId(R.id.managerIntroSave)).check(matches(not(isEnabled())));
            BookingStatusFigmaTest.capture("public-edit");
            String text = "가".repeat(149) + "\ud83d\ude03";
            onView(withId(R.id.managerIntroInput)).perform(replaceText(text + "나"), closeSoftKeyboard());
            onView(withId(R.id.managerIntroSave)).check(matches(not(isEnabled())));
            onView(withId(R.id.managerIntroInput)).perform(replaceText(text), closeSoftKeyboard());
            onView(withId(R.id.managerIntroSave)).perform(scrollTo(), click());
            onView(withId(R.id.managerIntroSave)).check(matches(not(isEnabled())));
            assertEquals(1, writes);
            assertEquals(text, saved);
            editor.onActivity(a -> {
                profile = new ManagerPublicProfile("합성 담당", "", "", "변경된 소개", List.of(), 37.2, 17, 6);
                saveResult.onError(ManagerRepository.MESSAGE_PROFILE_CHANGED);
            });
            onView(withId(R.id.managerIntroInput)).check(matches(withText(text)));
            onView(withId(R.id.managerIntroError)).check(matches(withText(R.string.public_manager_stale)));
            onView(withId(R.id.managerIntroSave)).check(matches(not(isEnabled())));
            onView(withId(R.id.managerIntroInput)).perform(replaceText("보관할 글"), closeSoftKeyboard());
            onView(withId(R.id.managerIntroSave)).check(matches(not(isEnabled())));
            onView(withId(R.id.managerIntroReload)).perform(scrollTo(), click());
            onView(withId(R.id.managerIntroInput)).check(matches(withText("변경된 소개")));
            onView(withId(R.id.managerIntroInput)).perform(replaceText("  수정된 소개  "), closeSoftKeyboard());
            onView(withId(R.id.managerIntroSave)).perform(scrollTo(), click());
            assertEquals(2, writes);
            assertEquals("수정된 소개", saved);
            editor.onActivity(a -> {
                saveResult.onSuccess(new ManagerPublicProfile("합성 담당", "", "", saved, List.of(), 37.2, 17, 7));
                assertTrue(a.isFinishing());
            });
        }
    }

    @Test public void signupPortraitIsOnlyPublishedAfterSavingAndDoesNotConsumeTheProof() throws Exception {
        org.junit.Assume.assumeTrue(com.example.bodeul.BuildConfig.INTEGRATED_PREVIEW);
        var context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        var sample = android.graphics.Bitmap.createBitmap(220, 320, android.graphics.Bitmap.Config.ARGB_8888);
        sample.eraseColor(android.graphics.Color.RED);
        var kind = ManagerSignupDrafts.Kind.PORTRAIT;
        assertTrue(ManagerSignupDrafts.save(context, "self", sample, sample));
        try (var editor = edit()) {
            var image = ManagerSignupDrafts.read(context, "self", kind);
            assertEquals(192, image.getHeight());
            onView(withId(R.id.managerIntroSignupPortrait)).perform(scrollTo(), click());
            onView(withText(R.string.optional_proof_apply)).perform(click());
            long deadline = android.os.SystemClock.elapsedRealtime() + 5000;
            var ready = new java.util.concurrent.atomic.AtomicBoolean();
            while (!ready.get() && android.os.SystemClock.elapsedRealtime() < deadline) {
                editor.onActivity(a -> ready.set(a.findViewById(R.id.managerIntroPortrait).getPaddingLeft() == 0));
                if (!ready.get()) android.os.SystemClock.sleep(40);
            }
            assertTrue(ready.get());
            assertEquals(0, writes);
            editor.recreate();
            onView(withId(R.id.managerIntroSave)).perform(scrollTo(), click());
            assertEquals(1, writes);
            assertEquals(profile.introduction(), saved);
            assertEquals(com.example.bodeul.data.ManagerPortrait.encode(image), savedPortrait);
            editor.onActivity(a -> saveResult.onSuccess(new ManagerPublicProfile(profile.name(), profile.joinedAt(), "",
                    saved, profile.badges(), profile.temperature(), profile.completedCount(), profile.version() + 1, savedPortrait)));
            deadline = android.os.SystemClock.elapsedRealtime() + 4000;
            while (ManagerSignupDrafts.available(context, "self", kind)
                    && android.os.SystemClock.elapsedRealtime() < deadline) android.os.SystemClock.sleep(40);
            assertFalse(ManagerSignupDrafts.available(context, "self", kind));
            assertTrue(ManagerSignupDrafts.available(context, "self", ManagerSignupDrafts.Kind.PROOF));
        } finally {
            for (var item : ManagerSignupDrafts.Kind.values()) ManagerSignupDrafts.remove(context, "self", item);
        }
    }

    @Test public void resettingPortraitWaitsForExplicitSaveAndKeepsIntroduction() {
        org.junit.Assume.assumeTrue(com.example.bodeul.BuildConfig.INTEGRATED_PREVIEW);
        var bitmap = android.graphics.Bitmap.createBitmap(100, 120, android.graphics.Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(android.graphics.Color.RED);
        profile = new ManagerPublicProfile(profile.name(), profile.joinedAt(), "", profile.introduction(),
                profile.badges(), profile.temperature(), profile.completedCount(), profile.version(),
                com.example.bodeul.data.ManagerPortrait.encode(bitmap));
        try (var editor = edit()) {
            editor.onActivity(a -> assertEquals(0, a.findViewById(R.id.managerIntroPortrait).getPaddingLeft()));
            onView(withId(R.id.managerIntroEditPortrait)).perform(scrollTo(), click());
            onView(withText(R.string.public_portrait_choose)).perform(scrollTo())
                    .check(matches(androidx.test.espresso.matcher.ViewMatchers.isCompletelyDisplayed()));
            onView(withText(R.string.portrait_reset)).perform(scrollTo())
                    .check(matches(androidx.test.espresso.matcher.ViewMatchers.isCompletelyDisplayed()))
                    .perform(click());
            assertEquals(0, writes);
            editor.recreate();
            editor.onActivity(a -> assertTrue(a.findViewById(R.id.managerIntroPortrait).getPaddingLeft() > 0));
            BookingWindow.dismissRestoredKeyboard(editor, R.id.managerIntroSave);
            onView(withId(R.id.managerIntroSave)).perform(scrollTo(), click());
            assertEquals(1, writes);
            assertEquals(profile.introduction(), saved);
            assertEquals("", savedPortrait);
        }
    }

    @Test public void unsavedDraftSurvivesRecreationAndResumeOnlyForSameVersion() {
        try (var editor = edit()) {
            String draft = "  매니저 소개 초안\n저장 전 내용  ";
            onView(withId(R.id.managerIntroInput)).perform(replaceText(draft), closeSoftKeyboard());
            editor.recreate();
            onView(withId(R.id.managerIntroInput)).check(matches(withText(draft)));
            editor.moveToState(Lifecycle.State.CREATED);
            editor.moveToState(Lifecycle.State.RESUMED);
            onView(withId(R.id.managerIntroInput)).check(matches(withText(draft)));
            onView(withId(R.id.managerIntroSave)).check(matches(isEnabled()));
            profile = new ManagerPublicProfile("합성 담당", "", "", "서버의 새 소개글", List.of(), 37.1, 18, 6);
            editor.recreate();
            onView(withId(R.id.managerIntroInput)).check(matches(withText(profile.introduction())));
            onView(withId(R.id.managerIntroSave)).check(matches(not(isEnabled())));
            assertEquals(0, writes);
        }
    }

    @Test public void pendingSaveSurvivesRotationAndExplicitReloadDiscardsSameVersionDraft() {
        try (var editor = edit()) {
            onView(withId(R.id.managerIntroInput)).perform(replaceText("변경 예정 소개"), closeSoftKeyboard());
            onView(withId(R.id.managerIntroSave)).perform(scrollTo(), click());
            editor.recreate();
            onView(withId(R.id.managerIntroInput)).check(matches(withText("변경 예정 소개")));
            onView(withId(R.id.managerIntroSave)).check(matches(not(isEnabled())));
            editor.onActivity(a -> saveResult.onError("합성 통신 오류"));
            BookingWindow.dismissRestoredKeyboard(editor, R.id.managerIntroReload);
            onView(withId(R.id.managerIntroReload)).perform(scrollTo(), click());
            onView(withId(R.id.managerIntroInput)).check(matches(withText(profile.introduction())));
            onView(withId(R.id.managerIntroSave)).check(matches(not(isEnabled())));
            assertEquals(1, writes);
        }
    }

    @Test public void connectionLossHidesDraftUntilRetryConfirmsOwnerAndVersion() {
        try (var editor = edit()) {
            String draft = "통신 복구 전 초안";
            onView(withId(R.id.managerIntroInput)).perform(replaceText(draft), closeSoftKeyboard());
            readError = ManagerRepository.MESSAGE_PROFILE_CONNECTION_LOST;
            editor.recreate();
            onView(withId(R.id.managerIntroInput)).check(doesNotExist());
            readError = null;
            onView(withText(R.string.state_action_retry)).perform(scrollTo(), click());
            onView(withId(R.id.managerIntroInput)).check(matches(withText(draft)));
            onView(withId(R.id.managerIntroSave)).check(matches(isEnabled()));
            readError = ManagerRepository.MESSAGE_PROFILE_CONNECTION_LOST;
            editor.recreate();
            onView(withId(R.id.managerIntroInput)).check(doesNotExist());
            profile = new ManagerPublicProfile("합성 담당", "", "", "최신 소개", List.of(), 36.5, 15, 6);
            readError = null;
            onView(withText(R.string.state_action_retry)).perform(scrollTo(), click());
            onView(withId(R.id.managerIntroInput)).check(matches(withText(profile.introduction())));
            onView(withId(R.id.managerIntroSave)).check(matches(not(isEnabled())));
            assertEquals(0, writes);
        }
    }

    @Test public void rejectedAccessDiscardsDraftEvenWhenSameAccountReturns() {
        try (var editor = edit()) {
            onView(withId(R.id.managerIntroInput)).perform(replaceText("저장 거부된 소개"), closeSoftKeyboard());
            onView(withId(R.id.managerIntroSave)).perform(scrollTo(), click());
            editor.onActivity(a -> saveResult.onError(ManagerRepository.MESSAGE_MATCH_APPROVAL));
            onView(withId(R.id.managerIntroInput)).check(doesNotExist());
            editor.recreate();
            onView(withId(R.id.managerIntroInput)).check(matches(withText(profile.introduction())));
            onView(withId(R.id.managerIntroInput)).perform(replaceText("조회 거부 전 초안"), closeSoftKeyboard());
            readError = "합성 오류";
            editor.recreate();
            onView(withId(R.id.managerIntroInput)).check(doesNotExist());
            readError = null;
            editor.recreate();
            onView(withId(R.id.managerIntroInput)).check(matches(withText(profile.introduction())));
        }
    }

    @Test public void switchingAccountPreventsReloadAndIgnoresLateSave() {
        try (var editor = edit()) {
            User owner = user;
            onView(withId(R.id.managerIntroInput)).perform(replaceText("이전 계정 소개"), closeSoftKeyboard());
            onView(withId(R.id.managerIntroSave)).perform(scrollTo(), click());
            editor.moveToState(Lifecycle.State.CREATED);
            user = new User("other", UserRole.MANAGER, "다른 계정", "other@example.invalid", "01000000001");
            editor.moveToState(Lifecycle.State.RESUMED);
            editor.onActivity(a -> {
                saveResult.onSuccess(new ManagerPublicProfile("합성 담당", "", "", saved, List.of(), 37.2, 17, 6));
                assertFalse(a.isFinishing());
            });
            onView(withId(R.id.managerIntroInput)).check(doesNotExist());
            assertEquals(com.example.bodeul.BuildConfig.INTEGRATED_PREVIEW ? 3 : 2, reads);
            user = owner;
            editor.recreate();
            onView(withId(R.id.managerIntroInput)).check(matches(withText(profile.introduction())));
            onView(withId(R.id.managerIntroSave)).check(matches(not(isEnabled())));
        }
    }

    private ActivityScenario<BatchPreviewActivities.Info> edit() {
        try (var scenario = home()) {
            onView(withId(R.id.buttonProfileView)).perform(click());
            onView(withId(R.id.publicManagerEdit)).perform(click());
            assertEquals(ProfileInfoActivity.class.getName(), target().getComponent().getClassName());
        }
        return ActivityScenario.launch(new Intent(target()).setClass(context(), BatchPreviewActivities.Info.class));
    }

    private Intent target() {
        assertNotNull(ProfilePreviewDependencies.lastNavigation);
        return ProfilePreviewDependencies.lastNavigation;
    }

    private ActivityScenario<ProfileFigmaPreviewActivity> home() {
        return ActivityScenario.launch(new Intent(context(), ProfileFigmaPreviewActivity.class).putExtra("manager", true));
    }

    private static Context context() {
        return InstrumentationRegistry.getInstrumentation().getTargetContext();
    }
}
