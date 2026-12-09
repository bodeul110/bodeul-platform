package com.example.bodeul.debug;

import android.content.Intent;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.example.bodeul.R;
import org.junit.Test;
import org.junit.runner.RunWith;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.closeSoftKeyboard;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.not;

@RunWith(AndroidJUnit4.class)
public class PatientFinalCheckFigmaTest {
    @Test public void capturesSyntheticEmptyAndCompletedDesignStates() {
        Intent intent = ManagerGuidePreviewActivity.createIntent(
                InstrumentationRegistry.getInstrumentation().getTargetContext(), "CARE_COMPLETION")
                .putExtra(ManagerGuidePreviewActivity.EXTRA_START_TIMELINE, false);
        try (ActivityScenario<ManagerGuidePreviewActivity> scenario = ActivityScenario.launch(intent)) {
            onView(withId(R.id.buttonAdvanceGuide)).perform(click());
            onView(withId(R.id.finalCheckEnd)).check(matches(not(isEnabled())));
            previewImage(scenario, "empty");
            onView(withId(R.id.finalCheckGood)).perform(click());
            onView(withId(R.id.finalCheckBelongings)).perform(scrollTo(), click());
            onView(withId(R.id.finalCheckNotify)).perform(scrollTo(), click());
            onView(withId(R.id.finalCheckNote)).perform(scrollTo(), replaceText("소지품을 모두 챙겼습니다."));
            closeSoftKeyboard();
            onView(withId(R.id.finalCheckGood)).perform(scrollTo());
            onView(withId(R.id.finalCheckEnd)).check(matches(isEnabled()));
            previewImage(scenario, "ready");
        }
    }

    private void previewImage(ActivityScenario<ManagerGuidePreviewActivity> scenario, String name) {
        // 실제 계정은 사용하지 않고 디버그 합성 미리보기의 레이아웃만 그린다.
        scenario.onActivity(activity -> {
            var fragment = activity.getSupportFragmentManager().findFragmentByTag("patient-final-check");
            android.view.View content = fragment.requireView();
            android.graphics.Bitmap image = android.graphics.Bitmap.createBitmap(content.getWidth(), content.getHeight(),
                    android.graphics.Bitmap.Config.ARGB_8888);
            content.draw(new android.graphics.Canvas(image));
            var dir = activity.getExternalFilesDir("final-check-qa");
            try (var out = new java.io.FileOutputStream(new java.io.File(dir, name + ".png"))) {
                org.junit.Assert.assertTrue(image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out));
            } catch (java.io.IOException error) { throw new AssertionError(error); }
            finally { image.recycle(); }
        });
    }

    @Test public void systemBackSavesDraftWithoutEndingCare() {
        Intent intent = ManagerGuidePreviewActivity.createIntent(
                InstrumentationRegistry.getInstrumentation().getTargetContext(), "CARE_COMPLETION")
                .putExtra(ManagerGuidePreviewActivity.EXTRA_START_TIMELINE, false);
        try (ActivityScenario<ManagerGuidePreviewActivity> ignored = ActivityScenario.launch(intent)) {
            onView(withId(R.id.buttonAdvanceGuide)).perform(click());
            onView(withId(R.id.finalCheckNormal)).perform(click());
            androidx.test.espresso.Espresso.pressBack();
            onView(withId(R.id.buttonAdvanceGuide)).perform(click());
            onView(withId(R.id.finalCheckNormal)).check(matches(isSelected()));
            onView(withId(R.id.finalCheckEnd)).check(matches(not(isEnabled())));
        }
    }

    @Test public void restoresSameSessionDraftAndEndsOnlyAfterRequiredInputs() {
        Intent intent = ManagerGuidePreviewActivity.createIntent(
                InstrumentationRegistry.getInstrumentation().getTargetContext(), "CARE_COMPLETION")
                .putExtra(ManagerGuidePreviewActivity.EXTRA_START_TIMELINE, false);
        try (ActivityScenario<ManagerGuidePreviewActivity> scenario = ActivityScenario.launch(intent)) {
            onView(withId(R.id.buttonAdvanceGuide)).perform(click());
            onView(withId(R.id.finalCheckEnd)).check(matches(not(isEnabled())));
            onView(withId(R.id.finalCheckTired)).perform(click());
            onView(withId(R.id.finalCheckEnd)).check(matches(not(isEnabled())));
            onView(withId(R.id.finalCheckBelongings)).perform(scrollTo(), click());
            onView(withId(R.id.finalCheckNotify)).perform(scrollTo(), click());
            String raw = "가".repeat(499) + "🙂";
            onView(withId(R.id.finalCheckNote)).perform(scrollTo(), replaceText(raw + "나"));
            closeSoftKeyboard();
            onView(withId(R.id.finalCheckCount)).check(matches(withText("500/500")));
            onView(withId(R.id.finalCheckBack)).perform(click());
            onView(withId(R.id.buttonAdvanceGuide)).perform(click());
            onView(withId(R.id.finalCheckNote)).check(matches(withText(raw)));
            onView(withId(R.id.finalCheckTired)).check(matches(isSelected()));
            onView(withId(R.id.finalCheckNotify)).check(matches(isChecked()));
            scenario.recreate();
            onView(withId(R.id.finalCheckBelongings)).check(matches(isChecked()));
            onView(withId(R.id.finalCheckNote)).check(matches(withText(raw)));
            onView(withId(R.id.finalCheckEnd)).perform(click());
            onView(withId(R.id.buttonFinalGuideFinish)).perform(click());
            onView(withId(R.id.managerGuideJournalContent)).check(matches(isDisplayed()));
        }
    }
}
