package com.example.bodeul.ui.booking;

import android.content.Context;
import android.content.Intent;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.data.PreviewCardWallet;
import com.example.bodeul.domain.model.BookingPaymentMethod;
import com.example.bodeul.domain.model.BookingRequestDraft;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class PreviewCheckoutTest {
    @Test public void cardChangeInvalidatesConsentAndReturnsOnlySyntheticIdentifier() {
        Assume.assumeTrue(BuildConfig.INTEGRATED_PREVIEW);
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String id = "qa-checkout-" + java.util.UUID.randomUUID();
        User user = new User(id, UserRole.PATIENT, "모의 환자", "test@example.test", "01000000000");
        PreviewCardWallet wallet = PreviewCardWallet.open(context, user);
        assertNotNull(wallet);
        var first = wallet.issue(0);
        var second = wallet.issue(1);
        assertTrue(wallet.save(null, first, true));
        assertTrue(wallet.save(null, second, false));
        var draft = BookingRequestDraft.builder().paymentMethod(BookingPaymentMethod.CARD).build();
        Intent intent = BookingPaymentApprovalActivity.createIntent(context,
                BookingPaymentCheckoutSnapshot.fromDraft(draft), true);
        BookingPaymentApprovalActivity.attachCards(intent, wallet);
        try (ActivityScenario<BookingPaymentApprovalActivity> screen = ActivityScenario.launchActivityForResult(intent)) {
            onView(withId(R.id.previewCardChoice)).check(matches(withSubstring(wallet.label(first))));
            onView(withId(R.id.checkBookingPaymentConsent)).perform(scrollTo(), click());
            onView(withId(R.id.previewCardChoice)).perform(scrollTo(), click());
            onView(withText(wallet.label(second))).inRoot(isDialog()).perform(click());
            onView(withId(R.id.checkBookingPaymentConsent)).check(matches(isNotChecked()));
            screen.recreate();
            onView(withId(R.id.previewCardChoice)).check(matches(withSubstring(wallet.label(second))));
            onView(withId(R.id.checkBookingPaymentConsent)).perform(scrollTo(), click());
            onView(withId(R.id.buttonBookingPaymentApprove)).perform(click());
            Intent data = screen.getResult().getResultData();
            assertNotNull(data);
            assertEquals(second.id(), data.getStringExtra(BookingPaymentApprovalActivity.CARD_ID));
            assertTrue(BookingPaymentApprovalActivity.parseResult(data).isCompleted());
        } finally {
            context.deleteSharedPreferences("preview_cards_" + id);
        }
    }
}
