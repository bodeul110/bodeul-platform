package com.example.bodeul.debug;

import static androidx.test.espresso.Espresso.closeSoftKeyboard;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isEnabled;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;

import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.CompanionSession;
import com.example.bodeul.ui.manager.ManagerGuideViewModel;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicReference;

/** 합성 세션에서 접수 직접 입력과 전송 확인을 분리해 검증한다. */
@RunWith(AndroidJUnit4.class)
public class ManagerGuideReceptionTest {
    private ActivityScenario<ManagerGuidePreviewActivity> launch() {
        return ActivityScenario.launch(ManagerGuidePreviewActivity.createIntent(
                InstrumentationRegistry.getInstrumentation().getTargetContext(), "RECEPTION_QUEUE"));
    }

    private void photo(ActivityScenario<ManagerGuidePreviewActivity> scenario) {
        scenario.onActivity(a -> a.nextTicketPhoto = com.google.android.gms.tasks.Tasks.forResult(
                android.graphics.Bitmap.createBitmap(320, 140, android.graphics.Bitmap.Config.ARGB_8888)));
        onView(withId(R.id.buttonGuideTicketPhoto)).perform(scrollTo(), click());
        onView(withText(R.string.guide_ticket_photo_select)).perform(click());
        WindowSettled.await();
    }

    @Test public void photoFallbackNeverChangesInputsUntilReviewedOrSendsToGuardian() {
        org.junit.Assume.assumeTrue(com.example.bodeul.BuildConfig.INTEGRATED_PREVIEW);
        try (var scenario = launch()) {
            fill();
            AtomicReference<String> original = new AtomicReference<>();
            scenario.onActivity(a -> original.set(session(a).getGuardianUpdate()));
            photo(scenario);
            onView(withId(R.id.ticketPhotoQueue)).perform(scrollTo(), replaceText("225"));
            onView(withId(R.id.ticketPhotoWait)).perform(scrollTo(), replaceText("0"));
            closeSoftKeyboard();
            onView(withId(R.id.ticketPhotoApply)).perform(scrollTo(), click());
            closeSoftKeyboard();
            onView(withId(R.id.ticketPhotoWait)).check(matches(
                    androidx.test.espresso.matcher.ViewMatchers.hasErrorText(InstrumentationRegistry.getInstrumentation()
                            .getTargetContext().getString(R.string.guide_reception_wait_required))));
            scenario.onActivity(a -> assertEquals("A-12", ((EditText) a.findViewById(
                    R.id.inputGuideReceptionQueue)).getText().toString()));
            onView(withId(R.id.ticketPhotoWait)).perform(scrollTo(), replaceText("25"));
            closeSoftKeyboard();
            onView(withId(R.id.ticketPhotoApply)).perform(scrollTo(), click());
            WindowSettled.await();
            onView(withId(R.id.inputGuideReceptionQueue)).check(matches(withText("225")));
            onView(withId(R.id.inputGuideReceptionWaitMinutes)).check(matches(withText("25")));
            scenario.onActivity(a -> assertEquals(original.get(), session(a).getGuardianUpdate()));
        }
    }

    @Test public void photoFromPreviousStepCannotReplaceTheManualQueue() {
        org.junit.Assume.assumeTrue(com.example.bodeul.BuildConfig.INTEGRATED_PREVIEW);
        try (var scenario = launch()) {
            fill();
            photo(scenario);
            onView(withId(R.id.ticketPhotoQueue)).perform(scrollTo(), replaceText("125"));
            onView(withId(R.id.ticketPhotoWait)).perform(scrollTo(), replaceText("30"));
            closeSoftKeyboard();
            scenario.onActivity(a -> session(a).setCurrentStepCode("VITALS_CHECK"));
            onView(withId(R.id.ticketPhotoApply)).perform(scrollTo(), click());
            WindowSettled.await();
            onView(withId(R.id.inputGuideReceptionQueue)).check(matches(withText("A-12")));
            onView(withId(R.id.inputGuideReceptionWaitMinutes)).check(matches(withText("35")));
        }
    }

    private CompanionSession session(ManagerGuidePreviewActivity activity) {
        return new ViewModelProvider(activity).get(ManagerGuideViewModel.class)
                .getUiState().getValue().dashboard.getSession();
    }

    private void fill() {
        onView(withId(R.id.inputGuideReceptionQueue)).perform(scrollTo(), replaceText("A-12"));
        onView(withId(R.id.inputGuideReceptionWaitMinutes)).perform(scrollTo(), replaceText("35"));
        closeSoftKeyboard();
    }

    @Test public void scanShowsOnlyQueueAndWaitAndRequiresExplicitReviewAndShare() {
        try (var scenario = launch()) {
            AtomicReference<String> original = new AtomicReference<>();
            scenario.onActivity(a -> {
                original.set(session(a).getGuardianUpdate());
                a.nextTicket = com.google.android.gms.tasks.Tasks.forResult("대기번호 A-01 대기시간 35분");
            });
            onView(withId(R.id.buttonGuideScanTicket)).perform(scrollTo(), click());
            onView(withId(android.R.id.button1)).perform(click());
            onView(withId(R.id.inputGuideReceptionQueue)).check(matches(withText("A-01")));
            onView(withId(R.id.inputGuideReceptionWaitMinutes)).check(matches(withText("35")));
            scenario.onActivity(a -> a.nextTicket = com.google.android.gms.tasks.Tasks.forResult("0511"));
            onView(withId(R.id.buttonGuideScanTicket)).perform(scrollTo(), click());
            onView(withId(android.R.id.button1)).perform(click());
            closeSoftKeyboard();
            onView(withId(R.id.inputGuideReceptionQueue)).check(matches(withText("0511")));
            onView(withId(R.id.inputGuideReceptionWaitMinutes)).check(matches(withText("")));
            onView(withId(R.id.buttonGuideReceptionShare)).check(matches(not(isEnabled())));
            scenario.onActivity(a -> assertEquals(original.get(), session(a).getGuardianUpdate()));
        }
    }

    @Test public void unknownCodeLeavesExistingManualEntryUnchanged() {
        try (var scenario = launch()) {
            fill();
            scenario.onActivity(a -> a.nextTicket = com.google.android.gms.tasks.Tasks.forResult(
                    "https://example.invalid/patient/123456"));
            onView(withId(R.id.buttonGuideScanTicket)).perform(scrollTo(), click());
            onView(withId(R.id.textGuideScanStatus)).check(matches(withText(R.string.guide_ticket_invalid)));
            onView(withId(R.id.inputGuideReceptionQueue)).check(matches(withText("A-12")));
            onView(withId(R.id.inputGuideReceptionWaitMinutes)).check(matches(withText("35")));
        }
    }

    @Test public void receiptRequiresBothFieldsAndImeDoneDoesNotSend() {
        try (ActivityScenario<ManagerGuidePreviewActivity> scenario = launch()) {
            onView(withId(R.id.buttonGuideReceptionShare)).check(matches(not(isEnabled())));
            scenario.onActivity(a -> {
                EditText queue = a.findViewById(R.id.inputGuideReceptionQueue);
                EditText minutes = a.findViewById(R.id.inputGuideReceptionWaitMinutes);
                assertFalse(queue.isSaveEnabled());
                assertFalse(minutes.isSaveEnabled());
                String before = session(a).getGuardianUpdate();
                queue.requestFocus();
                queue.setText("A-12");
                queue.onEditorAction(EditorInfo.IME_ACTION_NEXT);
                assertTrue(minutes.hasFocus());
                minutes.setText("000");
                assertFalse(a.findViewById(R.id.buttonGuideReceptionShare).isEnabled());
                minutes.setText("999");
                minutes.onEditorAction(EditorInfo.IME_ACTION_DONE);
                assertFalse(minutes.hasFocus());
                assertTrue(a.findViewById(R.id.buttonGuideReceptionShare).isEnabled());
                assertEquals(before, session(a).getGuardianUpdate());
                queue.setText("   ");
                assertFalse(a.findViewById(R.id.buttonGuideReceptionShare).isEnabled());
            });
            onView(withId(R.id.buttonGuideReceptionConfirm)).check(doesNotExist());
        }
    }

    @Test public void cancelKeepsCurrentInputButRecreationDoesNotRestorePrivateDraft() {
        try (ActivityScenario<ManagerGuidePreviewActivity> scenario = launch()) {
            fill();
            onView(withId(R.id.buttonGuideReceptionShare)).perform(scrollTo(), click());
            onView(withId(R.id.buttonGuideReceptionCancel)).perform(scrollTo(), click());
            onView(withId(R.id.inputGuideReceptionQueue)).check(matches(withText("A-12")));
            onView(withId(R.id.inputGuideReceptionWaitMinutes)).check(matches(withText("35")));
            scenario.recreate();
            onView(withId(R.id.inputGuideReceptionQueue)).check(matches(withText("")));
            onView(withId(R.id.inputGuideReceptionWaitMinutes)).check(matches(withText("")));
            onView(withId(R.id.buttonGuideReceptionShare)).check(matches(not(isEnabled())));
            scenario.onActivity(a -> assertFalse(((TextView) a.findViewById(
                    R.id.textGuideReceptionLastShare)).getText().toString().contains("A-12")));
        }
    }

    @Test public void refreshBetweenConfirmationAndSendPreservesNewerMessage() {
        try (ActivityScenario<ManagerGuidePreviewActivity> scenario = launch()) {
            fill();
            onView(withId(R.id.buttonGuideReceptionShare)).perform(scrollTo(), click());
            AtomicReference<Runnable> pending = new AtomicReference<>();
            scenario.onActivity(a -> {
                ManagerGuidePreviewRepository repository = (ManagerGuidePreviewRepository) a.provideManagerRepository();
                repository.dispatchDashboard = pending::set;
            });
            onView(withId(R.id.buttonGuideReceptionConfirm)).perform(scrollTo(), click());
            scenario.onActivity(a -> {
                ManagerGuidePreviewRepository repository = (ManagerGuidePreviewRepository) a.provideManagerRepository();
                repository.dispatchDashboard = Runnable::run;
                assertTrue(pending.get() != null);
                repository.dataRepository().getManagerDashboard(ManagerGuidePreviewRepository.MANAGER_ID)
                        .getSession().setGuardianUpdate("다른 기기의 최신 안내");
                pending.get().run();
            });
            onView(withId(R.id.buttonGuideReceptionConfirm)).check(doesNotExist());
            scenario.onActivity(a -> assertEquals("다른 기기의 최신 안내", session(a).getGuardianUpdate()));
        }
    }

    @Test public void changedStepInvalidatesAnAlreadyOpenConfirmation() {
        try (ActivityScenario<ManagerGuidePreviewActivity> scenario = launch()) {
            fill();
            onView(withId(R.id.buttonGuideReceptionShare)).perform(scrollTo(), click());
            scenario.onActivity(a -> session(a).setCurrentStepCode("VITALS_CHECK"));
            onView(withId(R.id.buttonGuideReceptionConfirm)).perform(scrollTo(), click());
            onView(withId(R.id.buttonGuideReceptionConfirm)).check(doesNotExist());
            scenario.onActivity(a -> assertFalse(String.valueOf(session(a).getGuardianUpdate()).contains("A-12")));
        }
    }
}
