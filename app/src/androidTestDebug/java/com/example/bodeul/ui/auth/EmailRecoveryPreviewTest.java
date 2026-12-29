package com.example.bodeul.ui.auth;

import static org.junit.Assert.*;

import android.content.Intent;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.data.PasswordRecovery;
import com.example.bodeul.data.coreapi.PreviewEmailRecovery;
import com.example.bodeul.debug.EmailRecoveryActivity;
import com.google.firebase.FirebaseOptions;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class EmailRecoveryPreviewTest {
    @Test public void onlyExactPreviewHostsAreAccepted() {
        String preview = "https://bodeul-core-api-preview-cyvvxy3kia-an.a.run.app";
        assertTrue(PreviewEmailRecovery.isPreview(preview));
        assertTrue(PreviewEmailRecovery.isPreview("https://bodeul-core-api-preview-533563500316.asia-northeast1.run.app"));
        assertFalse(PreviewEmailRecovery.isPreview(preview + ".example.org"));
        assertFalse(PreviewEmailRecovery.isPreview(preview + "@example.org"));
        assertFalse(PreviewEmailRecovery.isPreview(preview.replace("https", "http")));
        assertFalse(PreviewEmailRecovery.isPreview(preview.replace("-preview", "")));
    }

    @Test public void actualActivityUsesPreviewOnlyWhenEnabled() {
        var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Intent intent = new Intent(context, EmailRecoveryActivity.class)
                .putExtra(PasswordRecoveryActivity.EMAIL, "sample@example.org");
        try (ActivityScenario<EmailRecoveryActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(screen -> {
                assertEquals("sample@example.org", ((TextView) screen.findViewById(R.id.recoveryEmail)).getText().toString());
                PasswordRecovery service = ((PasswordRecoveryActivity) screen).provideRecovery();
                var options = FirebaseOptions.fromResource(context);
                boolean configured = options != null && "bodeul-dev".equals(options.getProjectId());
                assertEquals(BuildConfig.EMAIL_RECOVERY_PREVIEW && configured, service instanceof PreviewEmailRecovery);
                if (!configured || !BuildConfig.EMAIL_RECOVERY_PREVIEW) {
                    service.request("sample@example.org", result -> assertEquals(PasswordRecovery.Result.UNAVAILABLE, result));
                }
                assertFalse(((TextView) screen.findViewById(R.id.recoveryHelp)).isShown());
            });
        }
    }

    @Test public void normalAddressGetsCodeAndErrorsDoNotMentionLocalInbox() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            var vm = new PasswordRecoveryViewModel();
            vm.init(new PasswordRecovery.ByCode() {
                @Override public void request(String email, Callback done) {
                    assertEquals("sample@example.org", email);
                    done.accept(Result.SENT);
                }
                @Override public void verify(String digits, Callback done) {
                    done.accept(digits.equals("012345") ? Result.VERIFIED : Result.FAILED);
                }
                @Override public void change(String value, Callback done) { done.accept(Result.CHANGED); }
                @Override public void clear() {}
            }, "");
            vm.request("sample@example.org");
            assertEquals(PasswordRecoveryViewModel.Step.CODE, vm.page.getValue());
            assertTrue(vm.waitSeconds() > 0);
            vm.verify("999999");
            assertEquals(R.string.recovery_verify_failed, vm.error);
            vm.verify("012345");
            assertEquals(PasswordRecoveryViewModel.Step.PASSWORD, vm.page.getValue());
            vm.change("sample1234", "sample1234");
            assertEquals(PasswordRecoveryViewModel.Step.COMPLETE, vm.page.getValue());
        });
    }
}
