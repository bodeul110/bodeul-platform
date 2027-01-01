package com.example.bodeul.ui.auth;

import android.widget.TextView;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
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
