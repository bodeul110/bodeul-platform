package com.example.bodeul.debug;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.data.AuthRepository;
import com.example.bodeul.data.BookingRepository;
import com.example.bodeul.data.ManagerRepository;
import com.example.bodeul.data.PreviewCardWallet;
import com.example.bodeul.data.MockBodeulRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.coreapi.CoreApiAndroidRelease;
import com.example.bodeul.domain.model.*;
import com.example.bodeul.ui.booking.ClientProgressActivity;
import com.example.bodeul.ui.chat.CompanionChatActivity;
import com.example.bodeul.ui.health.HealthInfoActivity;
import com.example.bodeul.ui.profile.ProfileInfoActivity;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Proxy;
import com.example.bodeul.domain.model.ChatRoomUpdate;
import java.util.Arrays;
import java.util.Map;
import java.util.HashMap;
import java.util.List;
import org.junit.*;
import org.junit.runner.RunWith;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.*;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class FinalDetailBatchTest {
    private User user;
    private List<AppointmentRequest> appointments;
    private AppointmentRequestDetail detail;
    private ManagerDashboard manager;
    private ManagerSchedule schedule;
    private RepositoryCallback<List<AppointmentRequest>> pending;
    private RepositoryCallback<AppointmentRequestDetail> stream;
    private int listing, observing, closed, dashboard, roomLookups;
    private boolean failRooms, delayRooms;
    private RepositoryCallback<Map<String, ChatRoomUpdate>> roomCallback;
    private final Map<String, ChatRoomUpdate> updates = new HashMap<>();
    private boolean delayed, fail;
    private static Context context() { return InstrumentationRegistry.getInstrumentation().getTargetContext(); }
    private static User account(String id,UserRole role) { return new User(id,role,"테스트 사용자","qa@example.test","01000000000"); }
    private static AppointmentRequest row(String id,String hospital,AppointmentStatus state) {
        AppointmentRequest r = new AppointmentRequest(id,"p","g",hospital,"내과","2026-11-19 10:00","본관","",state,"m");
        r.setManagerProfile("테스트 매니저","","");
        return r;
    }
    @Before @SuppressWarnings("unchecked") public void setUp() {
        user = account("p",UserRole.PATIENT);
        appointments = Arrays.asList(row("one","가람병원",AppointmentStatus.IN_PROGRESS),row("two","새봄병원",AppointmentStatus.COMPLETED));
        MockBodeulRepository store = new MockBodeulRepository();
        AppointmentRequestDetail sample = store.getAppointmentRequestDetail("request-1");
        sample.getSession().setCurrentStepCode("HOSPITAL_ROUTE");
        detail = new AppointmentRequestDetail(sample.getAppointmentRequest(),null,null,null,sample.getSession(),null,
                new HospitalGuide("guide","가람병원","내과",Arrays.asList(
                        new GuideStep("MEETING_CONFIRMATION",1,"만남",""),new GuideStep("HOSPITAL_ROUTE",2,"병원",""),
                        new GuideStep("RECEPTION_QUEUE",3,"접수",""),new GuideStep("VITALS_CHECK",4,"기초 측정",""),
                        new GuideStep("MANAGER_JOURNAL",5,"비공개 일지",""))));
        manager = store.getManagerDashboard("manager-1");
        updates.put("one", new ChatRoomUpdate(System.currentTimeMillis() - 70000L, true, 2, "합성 채팅 미리보기"));
        updates.put("two", new ChatRoomUpdate(0, false));
        updates.put(manager.getAppointmentRequest().getId(), new ChatRoomUpdate(0, false));
        ProfilePreviewDependencies.auth = (AuthRepository)Proxy.newProxyInstance(AuthRepository.class.getClassLoader(),
                new Class[]{AuthRepository.class},(p,m,args) -> {
                    if (m.getName().equals("isFirebaseBacked")) return false;
                    if (m.getName().equals("loadOwnPhoto")) {
                        if (!user.getId().equals(args[0])) throw new AssertionError("다른 계정의 사진 요청");
                        ((RepositoryCallback<byte[]>) args[1]).onSuccess(null);
                        return null;
                    }
                    if (!m.getName().equals("getCurrentUser")) throw new AssertionError(m.getName());
                    ((RepositoryCallback<User>)args[0]).onSuccess(user); return null;
                });
        BatchPreviewActivities.bookings = (BookingRepository)Proxy.newProxyInstance(BookingRepository.class.getClassLoader(),
                new Class[]{BookingRepository.class},(p,m,args) -> {
                    if (!user.getId().equals(((User)args[0]).getId())) throw new AssertionError("요청 주체 불일치");
                    if (m.getName().equals("getChatActivity")) {
                        roomLookups++;
                        roomCallback = (RepositoryCallback<Map<String, ChatRoomUpdate>>) args[1];
                        if (!delayRooms) {
                            if (failRooms) roomCallback.onError("테스트");
                            else roomCallback.onSuccess(updates);
                        }
                        return null;
                    }
                    if (m.getName().equals("getMyAppointmentRequests")) {
                        listing++;
                        pending = (RepositoryCallback<List<AppointmentRequest>>)args[1];
                        if (!delayed) { if (fail) pending.onError("테스트"); else pending.onSuccess(appointments); }
                        return null;
                    }
                    if (m.getName().equals("observeAppointmentRequestDetail")) {
                        observing++;
                        stream = (RepositoryCallback<AppointmentRequestDetail>)args[2];
                        stream.onSuccess(detail);
                        return (Runnable)() -> closed++;
                    }
                    throw new AssertionError("허용되지 않은 저장소 호출: " + m.getName());
                });
        BatchPreviewActivities.managers = (ManagerRepository)Proxy.newProxyInstance(ManagerRepository.class.getClassLoader(),
                new Class[]{ManagerRepository.class},(p,m,args) -> {
                    if (m.getName().equals("supportsAppointmentSelection")) return schedule != null;
                    if (!user.getId().equals(args[0])) throw new AssertionError("매니저 불일치");
                    if (m.getName().equals("getManagerSchedule") && schedule != null) {
                        ((RepositoryCallback<ManagerSchedule>) args[1]).onSuccess(schedule);
                        return null;
                    }
                    if (!m.getName().equals("getManagerDashboard")) throw new AssertionError(m.getName());
                    dashboard++;
                    ((RepositoryCallback<ManagerDashboard>)args[1]).onSuccess(manager);
                    return null;
                });
    }
    @After public void tearDown() {
        BatchPreviewActivities.bookings = null; BatchPreviewActivities.managers = null;
        BatchPreviewActivities.version = null;
        ProfilePreviewDependencies.auth = null; ProfilePreviewDependencies.lastNavigation = null;
    }
    private static ActivityScenario<BatchPreviewActivities.Info> info(ProfileInfoActivity.Page p) {
        return ActivityScenario.launch(ProfileInfoActivity.createIntent(context(),p).setClass(context(),BatchPreviewActivities.Info.class));
    }
    private ActivityScenario<BatchPreviewActivities.Progress> progress(String id) {
        return ActivityScenario.launch(ClientProgressActivity.createIntent(context(),id).setClass(context(),BatchPreviewActivities.Progress.class));
    }
    @Test public void searchAndFiltersOpenOnlySelectedRoomWithoutFetchingOrMarkingMessages() {
        try (ActivityScenario<BatchPreviewActivities.Rooms> s = ActivityScenario.launch(BatchPreviewActivities.Rooms.class)) {
            onView(withText("가람병원")).check(matches(isDisplayed()));
            onView(withText("합성 채팅 미리보기")).check(matches(isDisplayed()));
            onView(withText("2")).check(matches(isDisplayed()));
            screenshot("rooms");
            onView(withId(R.id.batchRoomSearch)).perform(replaceText("새봄"),closeSoftKeyboard());
            onView(withText("가람병원")).check(doesNotExist());
            onView(withText("새봄병원")).check(matches(isDisplayed()));
            screenshot("search");
            onView(withText(R.string.batch_chat_active)).perform(click());
            onView(withText(R.string.batch_chat_no_match)).check(matches(isDisplayed()));
            onView(withText(R.string.batch_chat_unread)).perform(click());
            onView(withText(R.string.batch_chat_no_match)).check(matches(isDisplayed()));
            onView(withId(R.id.clearChatRoomSearch)).perform(click());
            onView(withId(R.id.batchRoomSearch)).check(matches(withText("")));
            onView(withText("가람병원")).check(matches(isDisplayed()));
            onView(withText("새봄병원")).check(doesNotExist());
            onView(withText(context().getString(R.string.batch_chat_minutes, 1))).check(matches(isDisplayed()));
            screenshot("unread");
            assertEquals(1, roomLookups);
            onView(withText(R.string.batch_all)).perform(click());
            onView(withText("새봄병원")).perform(click());
            assertEquals(CompanionChatActivity.class.getName(),ProfilePreviewDependencies.lastNavigation.getComponent().getClassName());
            assertEquals("two",ProfilePreviewDependencies.lastNavigation.getStringExtra("requestId"));
            assertEquals(1,listing); assertEquals(0,observing);
        }
    }
    @Test public void unreadRefreshOnReturnAndRetryNeverMarksReadOrInventsAnEmptyList() {
        failRooms = true;
        try (ActivityScenario<BatchPreviewActivities.Rooms> s = ActivityScenario.launch(BatchPreviewActivities.Rooms.class)) {
            onView(withText("가람병원")).check(matches(isDisplayed()));
            onView(withText("새봄병원")).check(doesNotExist());
            onView(withText(R.string.batch_chat_unread)).perform(click());
            onView(withText(R.string.batch_chat_unread_unavailable)).check(matches(isDisplayed()));
            onView(withText(R.string.batch_chat_unread_empty)).check(doesNotExist());
            failRooms = false;
            onView(withText(R.string.final_profile_retry)).perform(scrollTo(), click());
            onView(withText("가람병원")).check(matches(isDisplayed()));
            onView(withText("새봄병원")).check(doesNotExist());
            onView(withText(R.string.batch_chat_unread)).check((view, error) -> assertEquals(
                    context().getString(R.string.batch_chat_unread_new), androidx.core.view.ViewCompat.getStateDescription(view)));
            s.moveToState(Lifecycle.State.CREATED);
            updates.put("one", new ChatRoomUpdate(System.currentTimeMillis(), false));
            s.moveToState(Lifecycle.State.RESUMED);
            onView(withText(R.string.batch_chat_unread_empty)).check(matches(isDisplayed()));
            onView(withText("합성 채팅 미리보기")).check(doesNotExist());
            onView(withText(R.string.batch_chat_unread)).check((view, error) -> assertNull(
                    androidx.core.view.ViewCompat.getStateDescription(view)));
            assertEquals(3, roomLookups);
            assertEquals(0, observing);
        }
    }

    @Test public void guardianCannotReusePreviousMetadataOrListWithoutChatConsent() {
        delayRooms = true;
        try (ActivityScenario<BatchPreviewActivities.Rooms> s = ActivityScenario.launch(BatchPreviewActivities.Rooms.class)) {
            RepositoryCallback<Map<String, ChatRoomUpdate>> old = roomCallback;
            s.moveToState(Lifecycle.State.CREATED);
            user = account("g", UserRole.GUARDIAN);
            s.moveToState(Lifecycle.State.RESUMED);
            s.onActivity(a -> {
                roomCallback.onSuccess(java.util.Collections.emptyMap());
                old.onSuccess(updates);
            });
            onView(withText(R.string.batch_chat_no_rooms)).check(matches(isDisplayed()));
            onView(withText("합성 채팅 미리보기")).check(doesNotExist());
            onView(withText("가람병원")).check(doesNotExist());
            s.moveToState(Lifecycle.State.CREATED);
            delayRooms = false;
            failRooms = true;
            s.moveToState(Lifecycle.State.RESUMED);
            onView(withText(R.string.batch_data_error)).check(matches(isDisplayed()));
            onView(withText("가람병원")).check(doesNotExist());
        }
    }

    @Test public void oldListAndQueryDoNotCrossAccountOrSurviveFailure() {
        try (ActivityScenario<BatchPreviewActivities.Rooms> s = ActivityScenario.launch(BatchPreviewActivities.Rooms.class)) {
            onView(withId(R.id.batchRoomSearch)).perform(replaceText("새봄"),closeSoftKeyboard());
            RepositoryCallback<List<AppointmentRequest>> old = pending;
            s.moveToState(Lifecycle.State.CREATED);
            user = account("g",UserRole.GUARDIAN);
            delayed = true;
            s.moveToState(Lifecycle.State.RESUMED);
            s.onActivity(a -> { old.onSuccess(appointments); pending.onError("테스트"); });
            onView(withText("새봄병원")).check(doesNotExist());
            onView(withText(R.string.batch_data_error)).check(matches(isDisplayed()));
            delayed = false;
            BookingWindow.awaitInputReady(s, android.R.id.content);
            onView(withText(R.string.final_profile_retry)).perform(click());
            onView(withId(R.id.batchRoomSearch)).check(matches(withText("")));
            onView(withText("가람병원")).check(matches(isDisplayed()));
            onView(withText("테스트 매니저")).check(doesNotExist());
            onView(withText("새봄병원")).check(doesNotExist());
        }
    }
    @Test public void systemKeyboardLeavesSearchVisibleAndBottomTabsReturnOnDismiss() {
        try (ActivityScenario<BatchPreviewActivities.Rooms> s = ActivityScenario.launch(BatchPreviewActivities.Rooms.class)) {
            onView(withId(R.id.batchRoomSearch)).perform(click(),typeText("a"));
            onView(withId(R.id.batchRoomSearch)).check(matches(isCompletelyDisplayed()));
            awaitNavigation(s, false);
            onView(withId(R.id.batchRoomSearch)).perform(closeSoftKeyboard());
            awaitNavigation(s, true);
        }
    }
    private static void awaitNavigation(ActivityScenario<BatchPreviewActivities.Rooms> s,boolean visible) {
        long deadline = android.os.SystemClock.elapsedRealtime() + 5000;
        while (android.os.SystemClock.elapsedRealtime() < deadline) {
            boolean[] ready = {false};
            s.onActivity(a -> {
                android.view.View nav = a.findViewById(R.id.clientBottomNavigation);
                androidx.core.view.WindowInsetsCompat insets = androidx.core.view.ViewCompat.getRootWindowInsets(nav);
                ready[0] = insets != null && insets.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) != visible
                        && nav.isShown() == visible;
            });
            if (ready[0]) return;
            android.os.SystemClock.sleep(50);
        }
        fail("키보드와 하단 내비게이션 표시 전환 실패");
    }
    @Test public void managerGetsOnlyCurrentAssignmentNotPastRoomsOrPatientList() {
        user = account("manager-1",UserRole.MANAGER);
        try (ActivityScenario<BatchPreviewActivities.Rooms> s = ActivityScenario.launch(BatchPreviewActivities.Rooms.class)) {
            onView(withText(manager.getAppointmentRequest().getHospitalName())).check(matches(isDisplayed()));
            assertEquals(0,listing); assertEquals(1,dashboard);
            s.moveToState(Lifecycle.State.CREATED);
            manager.getSession().applyCompletionState(1L,"","",0,"",0L,java.util.Collections.emptyList());
            s.moveToState(Lifecycle.State.RESUMED);
            onView(withText(R.string.batch_chat_no_rooms)).check(matches(isDisplayed()));
        }
    }
    @Test public void managerRoomsDependOnCurrentScheduleAndHideEndedCareOnReturn() {
        user = account("m", UserRole.MANAGER);
        java.util.Map<String, ManagerSchedule.Action> actions = new java.util.HashMap<>();
        actions.put("one", ManagerSchedule.Action.RESUME);
        actions.put("two", ManagerSchedule.Action.REPORT_RETRY);
        schedule = new ManagerSchedule(appointments, actions, false);
        try (ActivityScenario<BatchPreviewActivities.Rooms> s = ActivityScenario.launch(BatchPreviewActivities.Rooms.class)) {
            onView(withText("가람병원")).check(matches(isDisplayed()));
            onView(withText("새봄병원")).check(doesNotExist());
            s.moveToState(Lifecycle.State.CREATED);
            actions.put("one", ManagerSchedule.Action.JOURNAL);
            schedule = new ManagerSchedule(appointments, actions, false);
            s.moveToState(Lifecycle.State.RESUMED);
            onView(withText("가람병원")).check(doesNotExist());
            onView(withText(R.string.batch_chat_no_rooms)).check(matches(isDisplayed()));
            assertEquals(0, listing);
            assertEquals(0, dashboard);
        }
    }
    @Test public void paymentQueryIsPatientOnlyAndErrorsAreNotShownAsEmpty() {
        try (ActivityScenario<BatchPreviewActivities.Payment> s = ActivityScenario.launch(BatchPreviewActivities.Payment.class)) {
            if (BuildConfig.INTEGRATED_PREVIEW) {
                onView(withText(R.string.preview_card_add)).check(matches(isDisplayed())).perform(click());
                assertEquals(com.example.bodeul.ui.profile.PreviewCardActivity.class.getName(),
                        ProfilePreviewDependencies.lastNavigation.getComponent().getClassName());
            } else {
                onView(withText(R.string.batch_payment_card_unavailable)).check(matches(isDisplayed()));
                onView(withText(R.string.batch_payment_card)).perform(scrollTo(), click());
                onView(withText(R.string.permission_guide_confirm)).inRoot(isDialog()).perform(click());
            }
            screenshot("payment");
            s.moveToState(Lifecycle.State.CREATED); fail = true; s.moveToState(Lifecycle.State.RESUMED);
            onView(withText(R.string.batch_data_error)).perform(scrollTo()).check(matches(isDisplayed()));
            onView(withText(R.string.batch_payment_none)).check(doesNotExist());
            int old = listing;
            s.moveToState(Lifecycle.State.CREATED); user = account("g",UserRole.GUARDIAN); s.moveToState(Lifecycle.State.RESUMED);
            onView(withText(R.string.batch_payment_patient_only)).perform(scrollTo()).check(matches(isDisplayed()));
            assertEquals(old,listing);
        }
    }
    @Test public void previewCardsRegisterChooseDefaultDeleteAndIsolateReceipt() {
        Assume.assumeTrue(BuildConfig.INTEGRATED_PREVIEW);
        user = account("qa-card-" + java.util.UUID.randomUUID(), UserRole.PATIENT);
        PreviewCardWallet wallet = PreviewCardWallet.open(context(), user);
        assertNotNull(wallet);
        String[] names = context().getResources().getStringArray(R.array.preview_card_issuers);
        try {
            for (int i = 0; i < 2; i++) {
                try (ActivityScenario<BatchPreviewActivities.Card> editor = ActivityScenario.launch(BatchPreviewActivities.Card.class)) {
                    onView(withText(R.string.preview_card_save)).check(matches(org.hamcrest.Matchers.not(isEnabled())));
                    onView(withText(R.string.preview_card_unselected)).perform(click());
                    onView(withText(names[i])).inRoot(isDialog()).perform(click());
                    onView(withText(R.string.preview_card_save)).perform(scrollTo(), click());
                }
            }
            assertEquals(2, wallet.cards().size());
            var original = wallet.cards().get(0);
            try (ActivityScenario<BatchPreviewActivities.Payment> screen = ActivityScenario.launch(BatchPreviewActivities.Payment.class)) {
                onView(withContentDescription(context().getString(R.string.preview_card_more, wallet.label(original))))
                        .perform(scrollTo(), click());
                onView(withText(R.string.preview_card_edit)).inRoot(isDialog()).perform(click());
            }
            Intent edit = ProfilePreviewDependencies.lastNavigation.setClass(context(), BatchPreviewActivities.Card.class);
            try (ActivityScenario<BatchPreviewActivities.Card> screen = ActivityScenario.launch(edit)) {
                onView(withText(names[0])).perform(click());
                onView(withText(names[2])).inRoot(isDialog()).perform(click());
                onView(withText(R.string.preview_card_save_changes)).perform(scrollTo(), click());
            }
            assertEquals(2, wallet.cards().size());
            assertEquals(2, wallet.cards().get(0).issuer());
            assertNull(wallet.find(original.id()));
            PreviewCardWallet.Card second = wallet.cards().get(1);
            try (ActivityScenario<BatchPreviewActivities.Payment> screen = ActivityScenario.launch(BatchPreviewActivities.Payment.class)) {
                String menu = context().getString(R.string.preview_card_more, wallet.label(second));
                onView(withContentDescription(menu)).perform(scrollTo(), click());
                onView(withText(R.string.preview_card_default_set)).inRoot(isDialog()).perform(click());
                screen.recreate();
                assertEquals(second, wallet.cards().get(0));
                wallet.record("booking", second);
                onView(withContentDescription(menu)).perform(scrollTo(), click());
                onView(withText(R.string.preview_card_remove)).inRoot(isDialog()).check(androidx.test.espresso.assertion.ViewAssertions.doesNotExist());
                androidx.test.espresso.Espresso.pressBack();
                WindowSettled.await();
                assertFalse(wallet.remove(second));
                var other = wallet.cards().get(1);
                String otherMenu = context().getString(R.string.preview_card_more, wallet.label(other));
                onView(withContentDescription(otherMenu)).perform(scrollTo(), click());
                onView(withText(R.string.preview_card_remove)).inRoot(isDialog()).perform(click());
                assertTrue(wallet.save(other, other, true));
                onView(withId(R.id.finalActionAccept)).inRoot(isDialog()).perform(click());
                assertEquals(2, wallet.cards().size());
                onView(withText(R.string.preview_card_stale)).inRoot(isDialog()).check(matches(isDisplayed()));
                androidx.test.espresso.Espresso.pressBack();
                WindowSettled.await();
                onView(withContentDescription(menu)).perform(scrollTo(), click());
                onView(withText(R.string.preview_card_remove)).inRoot(isDialog()).perform(click());
                onView(withId(R.id.finalActionAccept)).inRoot(isDialog()).perform(click());
                assertEquals(1, wallet.cards().size());
                assertFalse(wallet.remove(other));
                wallet.record("booking", wallet.cards().get(0));
                assertEquals(wallet.label(second), wallet.receipt("booking"));
                assertNull(PreviewCardWallet.open(context(), account("other", UserRole.PATIENT)).receipt("booking"));
                assertNull(PreviewCardWallet.open(context(), account(user.getId(), UserRole.GUARDIAN)));
                assertNull(PreviewCardWallet.open(context(), account(user.getId(), UserRole.MANAGER)));
            }
        } finally {
            context().deleteSharedPreferences("preview_cards_" + user.getId());
        }
    }

    @Test public void simulatedRefundOnlyAfterPaidBookingWasCanceled() {
        Assume.assumeTrue(BuildConfig.INTEGRATED_PREVIEW);
        appointments = Arrays.asList(
                payment("paid", "가상", AppointmentStatus.CANCELED, "PREVIEW_DEPOSIT_SIMULATED"),
                payment("released", "반납", AppointmentStatus.REQUESTED, "PREVIEW_DEPOSIT_SIMULATED"),
                payment("awaiting", "대기", AppointmentStatus.CANCELED, "PREVIEW_DEPOSIT_DUE"));
        try (ActivityScenario<BatchPreviewActivities.Payment> screen = ActivityScenario.launch(BatchPreviewActivities.Payment.class)) {
            String refund = context().getString(R.string.preview_refund_history,
                    new com.example.bodeul.ui.booking.BookingPresentationFormatter(context()).formatPrice(68000));
            onView(withText(refund)).perform(scrollTo()).check(matches(isDisplayed()));
            screen.recreate();
            onView(withText(refund)).check(matches(isEnabled()));
            onView(withText(R.string.payment_history_canceled)).check(matches(isEnabled()));
        }
    }

    @Test public void paymentHistoryLinksKnownReservationWithoutTreatingItAsStoredCard() {
        AppointmentRequest paid = new AppointmentRequest("payment-id","p",null,"늘봄병원","내과","2026-11-19 10:00","본관","",
                AppointmentStatus.MATCHED,"m","","","","","","","","","INDEPENDENT","ONE_WAY","ANY",
                "BANK_TRANSFER","",50000,0,0,50000);
        appointments = java.util.Collections.singletonList(paid);
        try (ActivityScenario<BatchPreviewActivities.Payment> s = ActivityScenario.launch(BatchPreviewActivities.Payment.class)) {
            onView(withText(new com.example.bodeul.ui.booking.BookingPresentationFormatter(context()).formatPrice(50000)))
                    .perform(scrollTo()).check(matches(isDisplayed()));
            onView(withText("늘봄병원")).perform(scrollTo(),click());
            assertEquals(com.example.bodeul.ui.booking.BookingStatusActivity.class.getName(),
                    ProfilePreviewDependencies.lastNavigation.getComponent().getClassName());
            assertEquals("payment-id",ProfilePreviewDependencies.lastNavigation.getStringExtra("requestId"));
        }
    }
    private static AppointmentRequest payment(String id, String name, AppointmentStatus state, String status) {
        AppointmentRequest r = new AppointmentRequest(id, "p", null, "새봄병원", "내과", "2027-01-09 12:30",
                "본관", "", state, "m", "", "", "", "", "", "", "", "", "INDEPENDENT", "ONE_WAY", "ANY",
                "BANK_TRANSFER", "", 68000, 0, 0, 68000, status, "", "", "");
        r.setManagerProfile(name, "", "");
        return r;
    }

    @Test public void paymentShowsManagerAndKeepsCanceledPreviewSeparateFromRefunds() {
        appointments = Arrays.asList(
                payment("one", "김예시", AppointmentStatus.MATCHED, "PREVIEW_DEPOSIT_SIMULATED"),
                payment("two", "긴이름 담당 매니저", AppointmentStatus.CANCELED, "PREVIEW_DEPOSIT_DUE"),
                payment("three", "이예시", AppointmentStatus.CANCELED, "REFUND_REQUESTED"));
        try (ActivityScenario<BatchPreviewActivities.Payment> s = ActivityScenario.launch(BatchPreviewActivities.Payment.class)) {
            onView(withText(R.string.match_payment_transfer_done)).check(matches(isEnabled()));
            onView(withText(R.string.match_payment_deposit_due)).check(doesNotExist());
            onView(withText(R.string.payment_history_canceled)).check(matches(isEnabled()));
            onView(withText(context().getString(R.string.payment_history_canceled_status,
                    context().getString(R.string.booking_payment_status_refund_requested)))).check(matches(isEnabled()));
            onView(withText(R.string.booking_payment_status_refunded)).check(doesNotExist());
            onView(withText("김예시 매니저")).perform(scrollTo()).check(matches(isDisplayed()));
            screenshot("payment-history");
            onView(withText("긴이름 담당 매니저")).perform(scrollTo()).check(matches(isDisplayed()));
            screenshot("payment-long");
            s.recreate();
            onView(withText("이예시 매니저")).perform(scrollTo(), click());
            assertEquals("three", ProfilePreviewDependencies.lastNavigation.getStringExtra("requestId"));
        }
    }

    @Test public void delayedPaymentResponseCannotReplaceGuardianViewAndErrorRetryWorks() {
        delayed = true;
        try (ActivityScenario<BatchPreviewActivities.Payment> s = ActivityScenario.launch(BatchPreviewActivities.Payment.class)) {
            RepositoryCallback<List<AppointmentRequest>> old = pending;
            s.onActivity(a -> old.onSuccess(null));
            onView(withText(R.string.batch_data_error)).perform(scrollTo()).check(matches(isDisplayed()));
            onView(withText(R.string.batch_payment_none)).check(doesNotExist());
            onView(withText(R.string.final_profile_retry)).perform(scrollTo(), click());
            assertEquals(2, listing);
            RepositoryCallback<List<AppointmentRequest>> next = pending;
            s.moveToState(Lifecycle.State.CREATED);
            user = account("g",UserRole.GUARDIAN);
            s.moveToState(Lifecycle.State.RESUMED);
            s.onActivity(a -> next.onSuccess(java.util.Collections.singletonList(
                    payment("one", "김예시", AppointmentStatus.MATCHED, "PREVIEW_DEPOSIT_SIMULATED"))));
            onView(withText("김예시 매니저")).check(doesNotExist());
            onView(withText(R.string.batch_payment_patient_only)).perform(scrollTo()).check(matches(isDisplayed()));
            assertEquals(2, listing);
        }
    }
    @Test public void timelineIsReadOnlyAndClearsRevokedOrMismatchedDetail() {
        user = account("g",UserRole.GUARDIAN);
        try (ActivityScenario<BatchPreviewActivities.Progress> s = progress("request-1")) {
            onView(withText(R.string.final_guide_group_2)).check(matches(isDisplayed()));
            onView(withText(R.string.batch_progress_now)).check(matches(isDisplayed()));
            onView(withText("비공개 일지")).check(doesNotExist());
            onView(withText(R.string.batch_report)).check(doesNotExist());
            screenshot("progress");
            RepositoryCallback<AppointmentRequestDetail> old = stream;
            s.onActivity(a -> { old.onError("공유 종료"); old.onSuccess(detail); });
            assertEquals(1,closed);
            onView(withText(R.string.final_guide_group_2)).check(doesNotExist());
            onView(withText(R.string.batch_data_error)).check(matches(isDisplayed()));
            onView(withText(R.string.final_profile_retry)).perform(click());
            s.moveToState(Lifecycle.State.CREATED);
            assertEquals(2,closed);
        }
        try (ActivityScenario<BatchPreviewActivities.Progress> s = progress("another")) {
            onView(withText(R.string.batch_progress_missing)).check(matches(isDisplayed()));
        }
        user = account("m",UserRole.MANAGER);
        int before = observing;
        try (ActivityScenario<BatchPreviewActivities.Progress> s = progress("request-1")) {
            onView(withText(R.string.batch_progress_missing)).check(matches(isDisplayed()));
            assertEquals(before,observing);
        }
    }
    @Test public void noticesKeepFilterAndReturnToListAfterRecreation() {
        try (var s = info(ProfileInfoActivity.Page.NOTICE)) {
            screenshot("notice-list");
            onView(withText(R.string.notice_cancel_title)).check(matches(isDisplayed()));
            onView(org.hamcrest.Matchers.allOf(withText(R.string.batch_update), isClickable()))
                    .perform(scrollTo(), click());
            onView(withText(R.string.notice_cancel_title)).check(doesNotExist());
            onView(withText(R.string.notice_chat_title)).perform(scrollTo(), click());
            onView(withText(R.string.notice_chat_body)).check(matches(isEnabled()));
            screenshot("notice-detail");
            s.recreate();
            onView(withText(R.string.notice_chat_body)).check(matches(isEnabled()));
            onView(withId(R.id.buttonSettingsDetailBack)).perform(click());
            onView(org.hamcrest.Matchers.allOf(withText(R.string.batch_update), isClickable()))
                    .check(matches(isSelected()));
            onView(withText(R.string.notice_cancel_title)).check(doesNotExist());
            onView(withText(R.string.notice_instruction_title)).perform(scrollTo(), click());
            onView(withText(R.string.notice_instruction_body)).check(matches(isEnabled()));
            androidx.test.espresso.Espresso.pressBack();
            onView(withText(R.string.notice_event_empty)).check(doesNotExist());
            onView(withText(R.string.batch_event)).perform(scrollTo(), click());
            s.recreate();
            onView(withText(R.string.notice_event_empty)).check(matches(isDisplayed()));
        }
    }

    @Test public void noticesRecheckRoleAndKeepOtherGuidesReachable() {
        user = account("m", UserRole.MANAGER);
        try (var s = info(ProfileInfoActivity.Page.NOTICE)) {
            onView(withText(R.string.notice_cancel_title)).check(doesNotExist());
            onView(org.hamcrest.Matchers.allOf(withText(R.string.batch_notice), isClickable()))
                    .perform(scrollTo(), click());
            onView(withText(R.string.notice_schedule_title)).perform(scrollTo(), click());
            onView(withText(R.string.notice_schedule_body)).check(matches(isEnabled()));
            s.moveToState(Lifecycle.State.CREATED);
            user = account("g", UserRole.GUARDIAN);
            s.moveToState(Lifecycle.State.RESUMED);
            onView(withText(R.string.notice_schedule_body)).check(doesNotExist());
            onView(withText(R.string.batch_all)).check(matches(isSelected()));
            BookingWindow.awaitInputReady(s, R.id.buttonSettingsDetailBack);
            onView(withText(R.string.notice_sharing_title)).perform(scrollTo(), click());
            onView(withText(R.string.notice_sharing_body)).check(matches(isEnabled()));
            androidx.test.espresso.Espresso.pressBack();
            onView(org.hamcrest.Matchers.allOf(withText(R.string.batch_other), isClickable()))
                    .perform(scrollTo(), click());
            onView(withText(R.string.client_home_notice_guardian_title)).perform(scrollTo(), click());
            onView(withText(R.string.client_home_notice_guardian_body)).check(matches(isEnabled()));
            onView(withText(R.string.notice_sharing_body)).check(doesNotExist());
            onView(withId(R.id.buttonSettingsDetailBack)).perform(click());
            onView(withText(R.string.client_home_notice_guardian_title)).check(matches(isDisplayed()));
            onView(withText(R.string.final_profile_support)).perform(scrollTo(), click());
            assertEquals(com.example.bodeul.ui.support.ClientSupportActivity.class.getName(),
                    ProfilePreviewDependencies.lastNavigation.getComponent().getClassName());
        }
    }
    @Test public void currentBuildHasNoUpdateButtonAndRetryCanOfferTeamUpdate() {
        BatchPreviewActivities.version = cb -> cb.onSuccess(new CoreApiAndroidRelease.Release(
                BuildConfig.VERSION_CODE, CoreApiAndroidRelease.Channel.TEAM));
        try (var screen = info(ProfileInfoActivity.Page.VERSION)) {
            onView(withText(R.string.finish_update)).check(doesNotExist());
            BatchPreviewActivities.version = cb -> cb.onError("오류");
            screen.recreate();
            onView(withText(R.string.finish_version_unavailable)).check(matches(isDisplayed()));
            onView(withText(R.string.finish_update)).check(doesNotExist());
            BatchPreviewActivities.version = cb -> cb.onSuccess(new CoreApiAndroidRelease.Release(
                    BuildConfig.VERSION_CODE + 1, CoreApiAndroidRelease.Channel.TEAM));
            onView(withText(R.string.final_profile_retry)).perform(click());
            onView(withText(context().getString(R.string.finish_version_older, BuildConfig.VERSION_NAME)))
                    .check(matches(isDisplayed()));
            onView(withText(R.string.finish_update)).perform(click());
            onView(withText(R.string.finish_team_update)).check(matches(isDisplayed()));
            assertNull(ProfilePreviewDependencies.lastNavigation);
        }
    }

    @Test public void newerReleaseOpensOnlyFixedDistributionLinks() {
        for (var channel : new CoreApiAndroidRelease.Channel[]{
                CoreApiAndroidRelease.Channel.PLAY, CoreApiAndroidRelease.Channel.FIREBASE}) {
            BatchPreviewActivities.version = cb -> cb.onSuccess(
                    new CoreApiAndroidRelease.Release(BuildConfig.VERSION_CODE + 1, channel));
            try (var screen = info(ProfileInfoActivity.Page.VERSION)) {
                ProfilePreviewDependencies.lastNavigation = null;
                onView(withText(R.string.finish_update)).perform(click());
                Intent target = ProfilePreviewDependencies.lastNavigation;
                assertNotNull(target);
                assertEquals(Intent.ACTION_VIEW, target.getAction());
                assertEquals(channel == CoreApiAndroidRelease.Channel.PLAY
                        ? "https://play.google.com/store/apps/details?id=" + context().getPackageName()
                        : "https://appdistribution.firebase.google.com/testerapps/", target.getDataString());
            }
        }
    }

    @Test public void policyFilterRestoresWithoutInventingDocumentsAndVersionMatchesBuild() {
        try (ActivityScenario<BatchPreviewActivities.Info> s = info(ProfileInfoActivity.Page.TERMS)) {
            onView(withText(R.string.batch_policy_terms)).perform(click());
            s.recreate();
            String expected = BuildConfig.INTEGRATED_PREVIEW || BuildConfig.PHONE_SIGNUP_EMULATOR
                    ? context().getString(R.string.preview_term_detail, context().getString(R.string.preview_service_body))
                    : context().getString(R.string.batch_policy_missing, context().getString(R.string.batch_policy_terms));
            onView(withText(expected)).check(matches(isDisplayed()));
            screenshot("terms");
        }
        try (ActivityScenario<BatchPreviewActivities.Info> s = info(ProfileInfoActivity.Page.NOTICE)) {
            screenshot("notices");
            onView(withText(R.string.batch_event)).perform(scrollTo(), click());
            onView(withText(R.string.notice_event_empty))
                    .check(matches(isDisplayed()));
        }
        try (ActivityScenario<BatchPreviewActivities.Info> s = info(ProfileInfoActivity.Page.VERSION)) {
            onView(withText(context().getString(R.string.batch_installed_version,BuildConfig.VERSION_NAME))).check(matches(isDisplayed()));
            screenshot("version");
        }
    }
    @Test public void onlyReportForSelectedCompletedSessionCanBeOpened() {
        detail.getAppointmentRequest().setStatus(AppointmentStatus.COMPLETED);
        try (ActivityScenario<BatchPreviewActivities.Progress> s = progress("request-1")) {
            for (String session : Arrays.asList("different", detail.getSession().getId())) {
                SessionReport report = new SessionReport("r",session,"","","","","","",null,"","");
                AppointmentRequestDetail updated = new AppointmentRequestDetail(detail.getAppointmentRequest(),null,null,null,
                        detail.getSession(),report,detail.getHospitalGuide());
                s.onActivity(a -> stream.onSuccess(updated));
                if (session.equals("different")) onView(withText(R.string.batch_report)).check(doesNotExist());
                else onView(withText(R.string.batch_report)).perform(scrollTo(),click());
            }
            assertEquals(com.example.bodeul.ui.report.FinalReportActivity.class.getName(),
                    ProfilePreviewDependencies.lastNavigation.getComponent().getClassName());
            assertEquals("request-1",ProfilePreviewDependencies.lastNavigation.getStringExtra("requestId"));
        }
    }
    @Test public void profileEditRetainsVerificationAndExistingHealthRoute() {
        user = account("g",UserRole.GUARDIAN);
        try (ActivityScenario<BatchPreviewActivities.Info> s = info(ProfileInfoActivity.Page.EDIT)) {
            screenshot("profile");
            onView(withId(R.id.batchEditPhoto)).perform(click());
            if (BuildConfig.INTEGRATED_PREVIEW) {
                onView(withText(R.string.portrait_scope)).inRoot(isDialog()).check(matches(isDisplayed()));
                onView(withText(android.R.string.cancel)).inRoot(isDialog()).perform(click());
            } else {
                onView(withText(R.string.portrait_unavailable)).inRoot(isDialog()).check(matches(isDisplayed()));
                onView(withText(R.string.permission_guide_confirm)).inRoot(isDialog()).perform(click());
            }
            onView(withId(R.id.batchEditName)).check(matches(withText(user.getName()))).perform(click());
            onView(withText(R.string.final_profile_name_verify)).inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withText(R.string.final_profile_edit_unavailable)).inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withId(R.id.stepRecordBack)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.batchEditName)).check(matches(withText(user.getName())));
            onView(withText(R.string.final_profile_account)).perform(click());
            onView(withText(R.string.final_profile_health)).inRoot(isDialog()).perform(click());
            assertEquals(HealthInfoActivity.class.getName(),ProfilePreviewDependencies.lastNavigation.getComponent().getClassName());
            onView(withText(R.string.final_profile_health)).perform(click());
            assertEquals(HealthInfoActivity.class.getName(),ProfilePreviewDependencies.lastNavigation.getComponent().getClassName());
        }
    }
    @Test public void guidebookOpensAllSevenArticlesAndKeepsRoleContent() {
        try (var s = info(ProfileInfoActivity.Page.GUIDEBOOK)) {
            onView(withId(R.id.settingsDetailTitle)).check(matches(withText(R.string.final_home_book)));
            s.onActivity(a -> {
                android.widget.LinearLayout rows = a.findViewById(R.id.settingsDetailContent);
                assertEquals(7, rows.getChildCount());
                int edge = Math.round(70 * a.getResources().getDisplayMetrics().density);
                for (int i = 0; i < rows.getChildCount(); i++) {
                    android.widget.ImageView image = rows.getChildAt(i).findViewById(R.id.imageNoticeBanner);
                    assertNotNull(image.getDrawable());
                    assertEquals(edge, image.getWidth());
                    assertEquals(edge, image.getHeight());
                }
            });
            screenshot("guidebook");
            int[] titles = { R.string.client_home_notice_prepare_title, R.string.client_home_notice_patient_title,
                    R.string.final_home_guide_steps_title, R.string.final_home_guide_support_title,
                    R.string.guidebook_price_title, R.string.guidebook_packing_title, R.string.guidebook_review_title };
            int[] bodies = { R.string.client_home_service_intro_dialog_body, R.string.client_home_notice_patient_body,
                    R.string.final_home_guide_steps_body, R.string.final_home_guide_support_body,
                    R.string.guidebook_price_body, R.string.guidebook_packing_body, R.string.guidebook_review_body };
            for (int i = 0; i < titles.length; i++) {
                onView(withText(titles[i])).perform(scrollTo(),click());
                onView(withText(bodies[i])).check(matches(isEnabled()));
                if (i == 5) screenshot("guidebook-article");
                onView(withId(R.id.buttonSettingsDetailBack)).perform(click());
                onView(withText(titles[i])).check(matches(isDisplayed()));
            }
            screenshot("guidebook-last");
        }
    }

    @Test public void guidebookRestoresReadingPositionAndRechecksRole() throws java.util.concurrent.TimeoutException {
        user = account("m",UserRole.MANAGER);
        try (var s = info(ProfileInfoActivity.Page.GUIDEBOOK)) {
            onView(withText(R.string.final_manager_notice_matching_title)).check(matches(isEnabled()));
            onView(withText(R.string.guidebook_packing_title)).perform(scrollTo(),click());
            s.recreate();
            onView(withText(R.string.guidebook_packing_manager)).check(matches(isEnabled()));
            onView(withText(R.string.final_home_support)).perform(scrollTo(),click());
            assertEquals(com.example.bodeul.ui.manager.ManagerSupportActivity.class.getName(),
                    ProfilePreviewDependencies.lastNavigation.getComponent().getClassName());
            androidx.test.espresso.Espresso.pressBack();
            onView(withText(R.string.guidebook_packing_title)).check(matches(isDisplayed()));
            onView(withText(R.string.final_manager_notice_matching_title)).perform(scrollTo(), click());
            s.moveToState(Lifecycle.State.CREATED);
            user = account("g", UserRole.GUARDIAN);
            s.moveToState(Lifecycle.State.RESUMED);
            onView(withText(R.string.final_manager_notice_matching_body)).check(doesNotExist());
            // 실기기는 RESUMED 이후에도 화면 전환 중이면 목록 터치를 받지 못한다.
            InstrumentationRegistry.getInstrumentation().getUiAutomation().waitForIdle(450, 5000);
            onView(withText(R.string.client_home_notice_guardian_title)).perform(scrollTo(),click());
            onView(withText(R.string.client_home_notice_guardian_body)).check(matches(isEnabled()));
            onView(withText(R.string.final_home_support)).perform(scrollTo(),click());
            assertEquals(com.example.bodeul.ui.support.ClientSupportActivity.class.getName(),
                    ProfilePreviewDependencies.lastNavigation.getComponent().getClassName());
            s.moveToState(Lifecycle.State.CREATED);
            user = null;
            s.moveToState(Lifecycle.State.RESUMED);
            onView(withText(R.string.client_home_notice_guardian_body)).check(doesNotExist());
            onView(withText(R.string.final_settings_account_read_error)).check(matches(isDisplayed()));
        }
    }

    private static void screenshot(String name) {
        String prefix = InstrumentationRegistry.getArguments().getString("captureBatch");
        if (prefix == null) return;
        android.app.Instrumentation i = InstrumentationRegistry.getInstrumentation();
        i.waitForIdleSync();
        try { i.getUiAutomation().waitForIdle(220,4000); } catch (java.util.concurrent.TimeoutException e) { throw new AssertionError(e); }
        Bitmap b = i.getUiAutomation().takeScreenshot();
        assertNotNull(b);
        File dir = new File(context().getFilesDir(),"detail-batch");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(dir,prefix+"-"+name+".png"))) {
            assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,out));
        } catch (java.io.IOException e) { throw new AssertionError(e); } finally { b.recycle(); }
    }
}
