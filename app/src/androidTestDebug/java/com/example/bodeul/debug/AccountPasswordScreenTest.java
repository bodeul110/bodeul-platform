package com.example.bodeul.debug;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.Intent;
import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.example.bodeul.R;
import com.example.bodeul.data.AuthRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.AccountSignInInfo;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.profile.AccountPasswordActivity;
import java.lang.reflect.Proxy;
import java.util.Collections;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class AccountPasswordScreenTest {
    private User user = new User("patient", UserRole.PATIENT, "김환자", "patient@example.test", "01000000000");
    private String provider = "password";
    private String email = user.getEmail();
    private RepositoryCallback<Void> response;
    private int requests;

    @Before @SuppressWarnings("unchecked") public void setup() {
        ProfilePreviewDependencies.auth = (AuthRepository) Proxy.newProxyInstance(AuthRepository.class.getClassLoader(),
                new Class<?>[]{AuthRepository.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getCurrentUser":
                            ((RepositoryCallback<User>) args[0]).onSuccess(user);
                            return null;
                        case "getAccountSignInInfo":
                            ((RepositoryCallback<AccountSignInInfo>) args[1]).onSuccess(new AccountSignInInfo(
                                    user.getId(), email, Collections.singleton(provider), null));
                            return null;
                        case "changeCurrentAccountPassword":
                            assertTrue(((AccountSignInInfo) args[0]).matches(user.getId(), email));
                            assertEquals("previous", args[1]);
                            assertEquals("new-value", args[2]);
                            requests++;
                            response = (RepositoryCallback<Void>) args[3];
                            return null;
                        default: throw new AssertionError(method.getName());
                    }
                });
    }

    @After public void clear() { ProfilePreviewDependencies.auth = null; }

    private ActivityScenario<AccountPasswordPreviewActivity> launch() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Intent intent = AccountPasswordActivity.createIntent(context, "patient")
                .setClass(context, AccountPasswordPreviewActivity.class);
        return ActivityScenario.launch(intent);
    }

    private static void fill(AccountPasswordActivity activity) {
        ((EditText) activity.findViewById(R.id.accountPasswordCurrent)).setText("previous");
        ((EditText) activity.findViewById(R.id.accountPasswordNext)).setText("new-value");
        ((EditText) activity.findViewById(R.id.accountPasswordRepeat)).setText("new-value");
    }

    private static void assertEmpty(AccountPasswordActivity activity) {
        for (int id : new int[]{R.id.accountPasswordCurrent, R.id.accountPasswordNext, R.id.accountPasswordRepeat}) {
            EditText input = activity.findViewById(id);
            assertEquals(0, input.length());
            assertFalse(input.isSaveEnabled());
            assertTrue(input.getTransformationMethod() instanceof PasswordTransformationMethod);
            assertEquals(InputType.TYPE_TEXT_VARIATION_PASSWORD, input.getInputType() & InputType.TYPE_MASK_VARIATION);
            assertTrue((input.getInputType() & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0);
            assertTrue((input.getImeOptions() & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0);
        }
    }

    @Test public void blankAndInvalidStatesNeverSubmit() {
        try (ActivityScenario<AccountPasswordPreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                assertTrue((a.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) != 0);
                assertEmpty(a);
                for (int id : new int[]{R.id.accountPasswordCurrent, R.id.accountPasswordNext, R.id.accountPasswordRepeat}) {
                    EditText field = a.findViewById(id);
                    int width = field.getWidth() - field.getCompoundPaddingLeft() - field.getCompoundPaddingRight();
                    assertTrue(field.getPaint().measureText(field.getHint().toString()) <= width);
                }
                View submit = a.findViewById(R.id.buttonAccountChange);
                assertEquals(View.GONE, submit.getVisibility());
                View back = a.findViewById(R.id.buttonSettingsDetailBack);
                float density = a.getResources().getDisplayMetrics().density;
                assertEquals(48f, back.getWidth() / density, 1f);
                assertEquals(30f, (back.getWidth() - back.getPaddingLeft() - back.getPaddingRight()) / density, 1f);
                EditText next = a.findViewById(R.id.accountPasswordNext);
                EditText repeat = a.findViewById(R.id.accountPasswordRepeat);
                TextView error = a.findViewById(R.id.accountPasswordError);
                ((EditText) a.findViewById(R.id.accountPasswordCurrent)).setText("previous");
                next.setText("short");
                assertEquals(a.getString(R.string.account_password_short), error.getText().toString());
                next.setText("previous");
                assertEquals(a.getString(R.string.account_password_same), error.getText().toString());
                next.setText("new-value ");
                assertEquals(a.getString(R.string.account_password_space), error.getText().toString());
                next.setText("new-value");
                repeat.setText("different");
                assertEquals(a.getString(R.string.account_password_mismatch), error.getText().toString());
                assertEquals(a.getColor(R.color.final_text_error), repeat.getCurrentTextColor());
                assertFalse(submit.isEnabled());
                submit.performClick();
                assertEquals(0, requests);
                repeat.setText("new-value");
                assertEquals(a.getColor(R.color.final_text_primary), repeat.getCurrentTextColor());
                assertEquals(View.GONE, error.getVisibility());
                assertTrue(submit.isEnabled());
                back.performClick();
                assertTrue(a.isFinishing());
            });
            assertEquals(0, requests);
        }
    }

    @Test public void keyboardAndClickSubmitOnlyOnceUntilExplicitRetry() {
        try (ActivityScenario<AccountPasswordPreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                fill(a);
                EditText repeat = a.findViewById(R.id.accountPasswordRepeat);
                repeat.onEditorAction(EditorInfo.IME_ACTION_DONE);
                View submit = a.findViewById(R.id.buttonAccountChange);
                assertFalse(submit.isEnabled());
                submit.performClick();
                assertEquals(1, requests);
                response.onError(a.getString(R.string.account_password_incorrect));
                TextView error = a.findViewById(R.id.accountPasswordError);
                assertEquals(a.getString(R.string.account_password_incorrect), error.getText().toString());
                assertTrue(submit.isEnabled());
                submit.performClick();
                assertEquals(2, requests);
                response.onSuccess(null);
                assertTrue(a.isFinishing());
            });
        }
    }

    @Test public void recreationKeepsOnlyPendingRequest() {
        try (ActivityScenario<AccountPasswordPreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                fill(a);
                a.findViewById(R.id.buttonAccountChange).performClick();
            });
            scenario.recreate();
            scenario.onActivity(a -> {
                assertEmpty(a);
                assertFalse(a.findViewById(R.id.accountPasswordCurrent).isEnabled());
                assertEquals(1, requests);
                response.onSuccess(null);
                assertTrue(a.isFinishing());
            });
        }
    }

    @Test public void backgroundDropsTypedValues() {
        try (ActivityScenario<AccountPasswordPreviewActivity> scenario = launch()) {
            scenario.onActivity(AccountPasswordScreenTest::fill);
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            scenario.onActivity(AccountPasswordScreenTest::assertEmpty);
            assertEquals(0, requests);
        }
    }

    @Test public void changedEmailCannotReceivePreviousResult() {
        try (ActivityScenario<AccountPasswordPreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                fill(a);
                a.findViewById(R.id.buttonAccountChange).performClick();
            });
            scenario.moveToState(Lifecycle.State.CREATED);
            email = "other@example.test";
            scenario.moveToState(Lifecycle.State.RESUMED);
            scenario.onActivity(a -> {
                response.onSuccess(null);
                assertNull(a.findViewById(R.id.accountPasswordCurrent));
                assertFalse(a.isFinishing());
            });
        }
    }

    @Test public void socialAndOtherAccountsCannotOpenForm() {
        provider = "google.com";
        try (ActivityScenario<AccountPasswordPreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> assertNull(a.findViewById(R.id.accountPasswordCurrent)));
        }
        provider = "password";
        user = new User("other", UserRole.GUARDIAN, "다른 계정", email, "01000000000");
        try (ActivityScenario<AccountPasswordPreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> assertNull(a.findViewById(R.id.accountPasswordCurrent)));
        }
        assertEquals(0, requests);
    }
}
