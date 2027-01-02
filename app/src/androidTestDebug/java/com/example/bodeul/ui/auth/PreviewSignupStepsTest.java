package com.example.bodeul.ui.auth;

import android.widget.TextView;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.data.QualificationSamples.Kind;
import com.example.bodeul.domain.model.UserRole;
import org.junit.Test;
import org.junit.runner.RunWith;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

@RunWith(AndroidJUnit4.class)
public class PreviewSignupStepsTest {
    @Test public void optionalCardCanBeReachedAndRequiredProofStaysRequired() {
        assumeTrue(BuildConfig.INTEGRATED_PREVIEW);
        var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        try (ActivityScenario<PhoneSignupActivity> scenario = ActivityScenario.launch(
                PhoneSignupActivity.intent(context, UserRole.MANAGER))) {
            scenario.onActivity(a -> {
                var model = new ViewModelProvider(a).get(SignupViewModel.class);
                model.send(a, "01000000000");
                model.email("sample@example.org");
                model.password(UserRole.MANAGER, "dummy-password", "dummy-password");
                assertTrue(model.beginPick(SignupViewModel.Step.PORTRAIT));
                model.picked(null, android.graphics.Bitmap.createBitmap(50, 50, android.graphics.Bitmap.Config.ARGB_8888));
                model.nextImage(true);
            });
            com.example.bodeul.debug.WindowSettled.await();
            scenario.onActivity(a -> {
                android.view.View pager = a.findViewById(R.id.signupDocumentPager);
                android.view.View required = a.findViewById(R.id.signupRequiredCard);
                android.view.View optional = a.findViewById(R.id.signupOptionalCard);
                assertTrue(required.getWidth() > 0 && required.getWidth() < pager.getWidth());
                assertTrue((a.getWindow().getAttributes().flags & android.view.WindowManager.LayoutParams.FLAG_SECURE) != 0);
                assertTrue(optional.getLeft() > required.getRight() && optional.getLeft() < pager.getWidth());
                assertTrue(a.findViewById(R.id.signupShowOptional).performClick());
            });
            awaitCard(scenario, true);
            scenario.onActivity(a -> {
                var model = new ViewModelProvider(a).get(SignupViewModel.class);
                assertTrue(a.findViewById(R.id.signupShowRequired).performClick());
                assertTrue(model.beginPick(SignupViewModel.Step.QUALIFICATION, Kind.PRIVATE));
                model.picked(null, android.graphics.Bitmap.createBitmap(50, 50, android.graphics.Bitmap.Config.ARGB_8888));
                model.nextImage(true);
                assertEquals(SignupViewModel.Step.QUALIFICATION, model.step.getValue());
                assertNull(model.preview(SignupViewModel.Step.QUALIFICATION));
                assertFalse(a.findViewById(R.id.signupNext).isEnabled());
            });
            awaitCard(scenario, false);
        }
    }

    private static void awaitCard(ActivityScenario<PhoneSignupActivity> scenario, boolean optional) {
        long deadline = android.os.SystemClock.uptimeMillis() + 4000;
        var remaining = new java.util.concurrent.atomic.AtomicInteger();
        do {
            scenario.onActivity(a -> {
                android.view.View pager = a.findViewById(R.id.signupDocumentPager);
                int expected = optional ? a.findViewById(R.id.signupOptionalCard).getRight() - pager.getWidth() : 0;
                remaining.set(Math.abs(expected - pager.getScrollX()));
            });
            if (remaining.get() <= 1) return;
            android.os.SystemClock.sleep(40);
        } while (android.os.SystemClock.uptimeMillis() < deadline);
        fail("서류 카드가 끝까지 이동하지 않음: " + remaining.get() + "px");
    }

    @Test public void managerSamplesAreOptionalToKeepAndClearedWhenLeavingRegistration() {
        assumeTrue(BuildConfig.INTEGRATED_PREVIEW);
        var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        try (ActivityScenario<PhoneSignupActivity> scenario = ActivityScenario.launch(
                PhoneSignupActivity.intent(context, UserRole.MANAGER))) {
            scenario.onActivity(a -> {
                var model = new ViewModelProvider(a).get(SignupViewModel.class);
                model.send(a, "01000000000");
                model.email("sample@example.org");
                model.password(UserRole.MANAGER, "dummy-password", "dummy-password");
                var portrait = android.graphics.Bitmap.createBitmap(100, 100, android.graphics.Bitmap.Config.ARGB_8888);
                var proof = android.graphics.Bitmap.createBitmap(200, 140, android.graphics.Bitmap.Config.ARGB_8888);
                assertFalse(model.beginPick(SignupViewModel.Step.PORTRAIT, Kind.CARE));
                assertTrue(model.beginPick(SignupViewModel.Step.PORTRAIT));
                model.picked(null, portrait);
                model.nextImage(true);
                assertTrue(model.beginPick(SignupViewModel.Step.QUALIFICATION));
                model.picked(null, proof);
                var choice = (android.widget.CompoundButton) a.findViewById(R.id.signupKeepDrafts);
                assertFalse(choice.isChecked());
                choice.performClick();
                assertTrue(model.keepSignupDrafts);
                for (Kind slot : Kind.values()) {
                    assertTrue(model.beginPick(SignupViewModel.Step.QUALIFICATION, slot));
                    model.picked(null, portrait);
                    assertSame(portrait, model.sample(slot));
                }
                assertFalse(model.keepSignupDrafts);
                assertFalse(choice.isChecked());
                assertTrue(a.findViewById(R.id.signupShowOptional).performClick());
                assertTrue(a.findViewById(R.id.optionalPrivate).findViewById(R.id.optionalReviewView).performClick());
                assertNull(model.sample(Kind.PRIVATE));
                assertTrue(model.beginPick(SignupViewModel.Step.QUALIFICATION, Kind.CARE));
                model.picked(null, null);
                assertSame(proof, model.preview(SignupViewModel.Step.QUALIFICATION));
                choice.performClick();
            });
            scenario.recreate();
            scenario.onActivity(a -> {
                var model = new ViewModelProvider(a).get(SignupViewModel.class);
                assertTrue(model.keepSignupDrafts);
                assertTrue(((android.widget.CompoundButton) a.findViewById(R.id.signupKeepDrafts)).isChecked());
                assertNotNull(model.sample(Kind.CARE));
                assertNotNull(model.sample(Kind.DEMENTIA));
                assertNull(model.sample(Kind.PRIVATE));
                model.back();
                model.back();
                model.back();
                assertEquals(SignupViewModel.Step.EMAIL, model.step.getValue());
                assertFalse(model.keepSignupDrafts);
                assertNull(model.preview(SignupViewModel.Step.PORTRAIT));
                assertNull(model.preview(SignupViewModel.Step.QUALIFICATION));
                for (Kind slot : Kind.values()) assertNull(model.sample(slot));
            });
        }
    }

    @Test public void previewCollectsContactWithoutSendingSmsOrCreatingAccounts() {
        assumeTrue(BuildConfig.INTEGRATED_PREVIEW);
        var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        try (ActivityScenario<PhoneSignupActivity> scenario = ActivityScenario.launch(
                PhoneSignupActivity.intent(context, UserRole.PATIENT))) {
            scenario.onActivity(a -> {
                var model = new ViewModelProvider(a).get(SignupViewModel.class);
                var input = (TextView) a.findViewById(R.id.signupInput);
                assertEquals(a.getString(R.string.preview_contact_title), ((TextView) a.findViewById(R.id.signupTitle)).getText().toString());
                input.setText("01012");
                a.findViewById(R.id.signupNext).performClick();
                assertEquals(SignupViewModel.Step.PHONE, model.step.getValue());
                assertEquals(R.string.signup_phone_error, model.error);
                input.setText("01000000000");
                a.findViewById(R.id.signupNext).performClick();
                assertEquals(SignupViewModel.Step.EMAIL, model.step.getValue());
                input.setText("sample@example.org");
                a.findViewById(R.id.signupNext).performClick();
                assertEquals(SignupViewModel.Step.PASSWORD, model.step.getValue());
                input.setText("dummy-password");
                ((TextView) a.findViewById(R.id.signupRepeat)).setText("dummy-password");
                a.findViewById(R.id.signupNext).performClick();
                assertEquals(SignupViewModel.Step.TERMS, model.step.getValue());
            });
            onView(withId(R.id.signupAll)).inRoot(isDialog()).perform(click());
            scenario.recreate();
            scenario.onActivity(a -> {
                assertEquals(SignupViewModel.Step.PASSWORD, new ViewModelProvider(a).get(SignupViewModel.class).step.getValue());
                assertEquals(0, ((TextView) a.findViewById(R.id.signupInput)).length());
            });
        }
    }
}
