package com.example.bodeul.debug;

import android.os.SystemClock;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.data.AuthRepository;
import com.example.bodeul.data.BookingRepository;
import com.example.bodeul.data.PreviewSettlementStore;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.debug.BatchPreviewActivities.Settlement;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.PreviewSettlement.Bank;
import com.example.bodeul.domain.model.PreviewSettlement.Wallet;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.*;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

@RunWith(AndroidJUnit4.class)
public class ManagerSettlementPreviewTest {
    private volatile User user;
    private volatile boolean completed;

    private static User manager() {
        return new User("qa-wallet-" + UUID.randomUUID(), UserRole.MANAGER,
                "모의 계정", "manager@example.invalid", "01000000000");
    }

    @Before @SuppressWarnings("unchecked")
    public void setUp() {
        assumeTrue(BuildConfig.INTEGRATED_PREVIEW && BuildConfig.MATCH_PAYMENT_PREVIEW);
        user = manager();
        completed = true;
        ProfilePreviewDependencies.auth = (AuthRepository) Proxy.newProxyInstance(AuthRepository.class.getClassLoader(),
                new Class[]{AuthRepository.class}, (p, method, args) -> {
                    assertEquals("getCurrentUser", method.getName());
                    ((RepositoryCallback<User>) args[0]).onSuccess(user);
                    return null;
                });
        BatchPreviewActivities.bookings = (BookingRepository) Proxy.newProxyInstance(BookingRepository.class.getClassLoader(),
                new Class[]{BookingRepository.class}, (p, method, args) -> {
                    assertEquals("getMyAppointmentRequests", method.getName());
                    assertEquals(user.getId(), ((User) args[0]).getId());
                    var booking = new AppointmentRequest("qa", "patient", "", "", "", "2027-01-02 12:00", "", "",
                            completed ? AppointmentStatus.COMPLETED : AppointmentStatus.CANCELED,
                            "manager-core-id", "", "", "", "", "", "", "", "", "", "", "", "CARD", "NONE",
                            40_000, 0, 0, 40_000, "PREVIEW_CARD_SIMULATED", "", "", "");
                    ((RepositoryCallback<List<AppointmentRequest>>) args[1]).onSuccess(Collections.singletonList(booking));
                    return null;
                });
    }

    @After public void tearDown() {
        ProfilePreviewDependencies.auth = null;
        BatchPreviewActivities.bookings = null;
    }

    @Test public void withdrawalSurvivesRestartWithoutCrossingAccounts() {
        User first = user;
        try (ActivityScenario<Settlement> screen = ActivityScenario.launch(Settlement.class)) {
            registerBank(screen);
            withdrawButton().perform(click());
            onView(withId(R.id.previewSettlementAmount)).perform(replaceText("40001"), closeSoftKeyboard());
            withdrawButton().check(matches(not(isEnabled())));
            onView(withId(R.id.previewSettlementAmount)).perform(replaceText("12500"));
            withdrawButton().check(matches(not(isEnabled())));
            onView(withId(R.id.previewSettlementAmount)).perform(replaceText("15000"), closeSoftKeyboard());
            withdrawButton().perform(click());
            onView(withText(R.string.permission_guide_confirm)).inRoot(isDialog()).perform(click());
            waitForText(screen, "25,000원");
            onView(withText(R.string.settlement_preview_completed)).inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withText(R.string.permission_guide_confirm)).inRoot(isDialog()).perform(click());
            onView(withText(R.string.settlement_preview_done)).perform(scrollTo()).check(matches(isDisplayed()));
            screen.recreate();
            waitForText(screen, "25,000원");
            user = manager();
            screen.recreate();
            waitForText(screen, "40,000원");
            withdrawButton().check(matches(not(isEnabled())));
            onView(withText("25,000원")).check(doesNotExist());
            user = first;
            screen.recreate();
            waitForText(screen, "25,000원");
        }
    }

    @Test public void changedIncomeRejectsConfirmation() {
        try (ActivityScenario<Settlement> screen = ActivityScenario.launch(Settlement.class)) {
            registerBank(screen);
            withdrawButton().perform(click());
            onView(withId(R.id.previewSettlementAmount)).perform(replaceText("1000"), closeSoftKeyboard());
            withdrawButton().perform(click());
            completed = false;
            onView(withText(R.string.permission_guide_confirm)).inRoot(isDialog()).perform(click());
            onView(withText(R.string.settlement_preview_error)).check(matches(isDisplayed()));
            completed = true;
            screen.recreate();
            waitForText(screen, "40,000원");
            onView(withText(R.string.settlement_preview_history)).perform(scrollTo(), click());
            onView(withText(R.string.settlement_preview_no_withdrawals)).perform(scrollTo()).check(matches(isDisplayed()));
        }
    }

    @Test public void staleWalletCannotCommitTwice() throws Exception {
        var store = new PreviewSettlementStore(InstrumentationRegistry.getInstrumentation().getTargetContext());
        CountDownLatch done = new CountDownLatch(2);
        AtomicInteger saved = new AtomicInteger();
        RepositoryCallback<Wallet> callback = new RepositoryCallback<Wallet>() {
            @Override public void onSuccess(Wallet result) { saved.incrementAndGet(); done.countDown(); }
            @Override public void onError(String message) { done.countDown(); }
        };
        store.update(user.getId(), Wallet.empty(), old -> old.select(Bank.BLUE), callback);
        store.update(user.getId(), Wallet.empty(), old -> old.select(Bank.GREEN), callback);
        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals(1, saved.get());
    }

    private static androidx.test.espresso.ViewInteraction withdrawButton() {
        return onView(allOf(withText(R.string.settlement_preview_request), isAssignableFrom(Button.class)));
    }

    private static void registerBank(ActivityScenario<Settlement> screen) {
        waitForText(screen, "40,000원");
        withdrawButton().check(matches(not(isEnabled())));
        onView(withText(R.string.settlement_preview_choose)).perform(click());
        onView(allOf(withText(R.string.settlement_preview_choose), isClickable())).perform(click());
        onView(withText("보들 가상은행")).inRoot(isDialog()).perform(click());
        onView(withText("TEST-BLUE")).check(matches(isDisplayed()));
        // 선택창이 닫히는 전환 중의 좌표 탭 대신 노출된 실제 등록 버튼을 한 번만 누른다.
        onView(withText(R.string.settlement_preview_save)).check(matches(allOf(isDisplayed(), isEnabled())));
        screen.onActivity(activity -> {
            ArrayList<View> found = new ArrayList<>();
            activity.findViewById(R.id.settingsDetailRoot).findViewsWithText(found,
                    activity.getString(R.string.settlement_preview_save), View.FIND_VIEWS_WITH_TEXT);
            assertEquals(1, found.size());
            assertTrue(found.get(0).performClick());
        });
        waitForText(screen, "40,000원");
        withdrawButton().check(matches(isEnabled()));
    }

    private static void waitForText(ActivityScenario<Settlement> screen, String text) {
        long until = SystemClock.uptimeMillis() + 5_000;
        ArrayList<View> candidates = new ArrayList<>();
        while (SystemClock.uptimeMillis() < until) {
            screen.onActivity(activity -> activity.findViewById(R.id.settingsDetailContent)
                    .findViewsWithText(candidates, text, View.FIND_VIEWS_WITH_TEXT));
            if (!candidates.isEmpty()) return;
            SystemClock.sleep(40);
        }
        screen.onActivity(activity -> {
            TextView title = activity.findViewById(R.id.settingsDetailTitle);
            fail("모의 정산 조회 시간 초과: " + title.getText()
                    + ", 처리 중=" + activity.findViewById(R.id.settingsDetailProgress).isShown()
                    + ", 인증 오류=" + activity.findViewById(R.id.settingsDetailState).isShown());
        });
    }
}
