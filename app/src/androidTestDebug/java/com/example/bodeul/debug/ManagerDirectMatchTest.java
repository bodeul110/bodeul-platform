package com.example.bodeul.debug;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.view.View;
import android.widget.ListView;
import android.widget.NumberPicker;
import android.widget.TextView;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.domain.model.ManagerMatchOffer;
import com.example.bodeul.ui.manager.ManagerActivity;
import com.example.bodeul.ui.manager.ManagerAssignmentActivity;
import com.google.android.material.slider.RangeSlider;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.TimeoutException;

import org.junit.Test;
import org.junit.runner.RunWith;

import static androidx.test.espresso.Espresso.onData;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.pressBack;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.anything;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ManagerDirectMatchTest {
    private ActivityScenario<ManagerHomeFigmaPreviewActivity> launch(String mode) {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Intent intent = ManagerActivity.createTabIntent(context, R.id.navManagerMatching)
                .setClass(context, ManagerHomeFigmaPreviewActivity.class).putExtra("scenario", mode);
        return ActivityScenario.launch(intent);
    }

    private void open() {
        onData(anything()).inAdapterView(withId(R.id.listMatchOffers)).atPosition(0).perform(click());
        onView(withId(R.id.panelMatchDetail)).check(matches(isDisplayed()));
        onView(withId(R.id.buttonMatchSubmit)).check(matches(withText(R.string.match_submit)));
    }

    @Test public void confirmShowsOnlyAuthorizedDetailsThenUpdatesHistory() {
        try (var scenario = launch("match-success")) {
            onView(withId(R.id.listMatchOffers)).check(matches(isDisplayed()));
            capture("offers");
            open();
            onView(withText(R.string.match_privacy)).check(matches(isDisplayed()));
            onView(withId(R.id.panelMatchDetail)).check(matches(not(hasDescendant(withText("합성환자")))));
            onView(withId(R.id.buttonMatchNotes)).check(matches(not(isDisplayed())));
            capture("detail");
            onView(withId(R.id.buttonMatchSubmit)).perform(click());
            onView(withId(R.id.textMatchResult)).inRoot(isDialog()).check(matches(withText(R.string.match_done)));
            onView(withId(R.id.textMatchResultBody)).inRoot(isDialog()).check(matches(withText(containsString("합성환자"))));
            capture("confirmed");
            onView(withId(R.id.buttonMatchResultDetail)).inRoot(isDialog()).perform(scrollTo(), click());
            onView(withText("합성환자")).perform(scrollTo()).check(matches(isDisplayed()));
            onView(withId(R.id.buttonMatchSubmit)).check(matches(withText(R.string.match_history)));
            capture("authorized");
            scenario.onActivity(a -> assertEquals(0, a.instructionLoads));
            onView(withId(R.id.buttonMatchNotes)).perform(scrollTo(), click());
            scenario.onActivity(a -> assertEquals(BuildConfig.CARE_DETAILS_PREVIEW ? 1 : 0, a.instructionLoads));
            if (BuildConfig.CARE_DETAILS_PREVIEW) {
                onView(withText("1. 새로 조회한 질문")).inRoot(isDialog()).perform(scrollTo()).check(matches(isDisplayed()));
            }
            onView(withText("검증용 전달사항")).inRoot(isDialog()).perform(scrollTo()).check(matches(isDisplayed()));
            capture("notes");
            BookingWindow.awaitIdle();
            onView(withId(R.id.buttonMatchClose)).inRoot(isDialog()).perform(click());
            BookingWindow.awaitIdle();
            onView(withId(R.id.buttonMatchSubmit)).perform(click());
            onView(withId(R.id.managerAppointmentsPanel)).check(matches(isDisplayed()));
            onView(allOf(withId(R.id.textManagerMatchingHospital), withText("서울대학교병원")))
                    .perform(scrollTo()).check(matches(isDisplayed()));
            scenario.onActivity(a -> {
                assertEquals(1, a.matchSubmissions);
                assertEquals(1, a.matchDetailLoads);
                assertEquals(2, a.appointmentLoads);
            });
            pressBack();
            scenario.onActivity(a -> assertEquals(5, ((ListView) a.findViewById(R.id.listMatchOffers)).getCount()));
        }
    }

    @Test public void confirmedOfferOpensTheSameAssignmentDetailAndRefreshesOnReturn() {
        try (var scenario = launch("match-assignment")) {
            open();
            onView(withId(R.id.buttonMatchSubmit)).perform(click());
            onView(withId(R.id.buttonMatchResultDetail)).inRoot(isDialog()).perform(scrollTo(), click());
            scenario.onActivity(a -> {
                assertEquals(ManagerAssignmentActivity.class.getName(), a.lastNavigation.getComponent().getClassName());
                assertEquals(ManagerHomeFigmaPreviewActivity.offers().get(0).getId().toString(),
                        a.lastNavigation.getStringExtra("assignment.requestId"));
            });
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            onView(withId(R.id.panelMatchDetail)).check(matches(not(isDisplayed())));
            scenario.onActivity(a -> assertEquals(5, ((ListView) a.findViewById(R.id.listMatchOffers)).getCount()));
        }
    }

    @Test public void existingAssignmentsStayReachableWhenAManagerCannotSelfAssign() {
        try (var scenario = launch("match-legacy")) {
            onView(withId(R.id.managerAppointmentsPanel)).check(matches(isDisplayed()));
            onView(withId(R.id.panelMatchBoard)).check(matches(not(isDisplayed())));
            onView(withId(R.id.buttonMatchReturn)).check(matches(not(isDisplayed())));
            scenario.onActivity(a -> assertEquals(0, a.offerLoads));
            pressBack();
            onView(withId(R.id.managerContentContainer)).check(matches(isDisplayed()));
        }
        try (var scenario = launch("match-denied")) {
            onView(withId(R.id.textMatchState)).check(matches(withText(R.string.match_approved_only)));
            onView(withId(R.id.buttonMatchHistory)).perform(click());
            onView(withId(R.id.managerAppointmentsPanel)).check(matches(isDisplayed()));
            scenario.onActivity(a -> assertEquals(0, a.matchSubmissions));
        }
    }

    @Test public void pendingPreviewDepositDoesNotOpenPatientDetailsOrStartCompanionship() {
        try (var scenario = launch("match-wait")) {
            open();
            onView(withId(R.id.buttonMatchSubmit)).perform(click());
            scenario.onActivity(a -> a.pendingClaim.onSuccess(ManagerMatchOffer.Result.DEPOSIT_PENDING));
            onView(withId(R.id.textMatchResult)).inRoot(isDialog())
                    .check(matches(withText(R.string.match_deposit_pending)));
            onView(withId(R.id.textMatchResultBody)).inRoot(isDialog())
                    .check(matches(withText(R.string.match_deposit_pending_message)));
            onView(withId(R.id.buttonMatchResultDetail)).inRoot(isDialog()).check(matches(not(isDisplayed())));
            capture("deposit-pending");
            BookingWindow.awaitIdle();
            onView(withId(R.id.buttonMatchConfirm)).inRoot(isDialog()).perform(click());
            BookingWindow.awaitIdle();
            onView(withId(R.id.listMatchOffers)).check(matches(isDisplayed()));
            scenario.onActivity(a -> {
                assertEquals(1, a.matchSubmissions);
                assertEquals(0, a.matchDetailLoads);
                assertEquals(2, a.offerLoads);
            });
        }
    }

    @Test public void takenAndChangedDoNotFetchPatientData() {
        for (String mode : new String[]{"match-taken", "match-changed"}) {
            try (var scenario = launch(mode)) {
                open();
                onView(withId(R.id.buttonMatchSubmit)).perform(click());
                onView(withId(R.id.textMatchResult)).inRoot(isDialog()).check(matches(withText(R.string.match_fail)));
                onView(withId(R.id.textMatchResultBody)).inRoot(isDialog()).check(matches(withText(
                        mode.equals("match-taken") ? R.string.match_taken : R.string.match_changed)));
                onView(withId(R.id.buttonMatchResultDetail)).inRoot(isDialog()).check(matches(not(isDisplayed())));
                onView(withText(R.string.match_visit_at)).inRoot(isDialog()).check(matches(isDisplayed()));
                capture(mode);
                onView(withId(R.id.buttonMatchConfirm)).inRoot(isDialog()).perform(click());
                onView(withId(R.id.listMatchOffers)).check(matches(isDisplayed()));
                scenario.onActivity(a -> {
                    assertEquals(0, a.matchDetailLoads);
                    assertEquals(2, a.offerLoads);
                });
            }
        }
    }

    @Test public void uncertainAndConfirmedButMissingDetailAreNotTreatedAsRejection() {
        for (String mode : new String[]{"match-lost", "match-detail-error"}) {
            try (var scenario = launch(mode)) {
                open();
                onView(withId(R.id.buttonMatchSubmit)).perform(click());
                onView(withId(R.id.textMatchResult)).inRoot(isDialog()).check(matches(withText(
                        mode.equals("match-lost") ? R.string.match_unknown : R.string.match_done)));
                onView(withId(R.id.buttonMatchConfirm)).inRoot(isDialog())
                        .check(matches(withText(R.string.match_show_history))).perform(click());
                onView(withId(R.id.managerAppointmentsPanel)).check(matches(isDisplayed()));
                scenario.onActivity(a -> assertEquals(1, a.matchSubmissions));
            }
        }
    }

    @Test public void lateInstructionsCannotReopenConfirmedMatchAfterAuthLoss() {
        org.junit.Assume.assumeTrue(BuildConfig.CARE_DETAILS_PREVIEW);
        try (var scenario = launch("match-notes-wait")) {
            open();
            onView(withId(R.id.buttonMatchSubmit)).perform(click());
            BookingWindow.awaitIdle();
            onView(withId(R.id.buttonMatchResultDetail)).inRoot(isDialog()).perform(scrollTo(), click());
            BookingWindow.awaitIdle();
            onView(withId(R.id.buttonMatchNotes)).perform(scrollTo(), click()).check(matches(not(isEnabled())));
            scenario.onActivity(a -> {
                assertNotNull(a.deliverInstructions);
                a.authFailure = true;
            });
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            scenario.onActivity(a -> a.deliverInstructions.run());
            BookingWindow.awaitIdle();
            onView(withId(R.id.layoutMatchNotes)).check(androidx.test.espresso.assertion.ViewAssertions.doesNotExist());
            onView(withId(R.id.panelMatchDetail)).check(matches(not(isDisplayed())));
        }
    }

    @Test public void cannotDoubleSubmitOrShowOldResponseAfterAuthLoss() {
        try (var scenario = launch("match-wait")) {
            open();
            onView(withId(R.id.buttonMatchSubmit)).perform(click()).check(matches(not(isEnabled())));
            scenario.onActivity(a -> {
                a.findViewById(R.id.buttonMatchSubmit).performClick();
                assertEquals(1, a.matchSubmissions);
                a.authFailure = true;
            });
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            scenario.onActivity(a -> {
                a.pendingClaim.onSuccess(ManagerMatchOffer.Result.CONFIRMED);
                assertEquals(0, a.matchDetailLoads);
                assertEquals(View.GONE, a.findViewById(R.id.panelMatchDetail).getVisibility());
                assertEquals(View.GONE, a.findViewById(R.id.panelMatchBoard).getVisibility());
            });
        }
    }

    @Test public void lateListCannotReplaceHistoryAndFailuresCanRetry() {
        try (var scenario = launch("match-pending")) {
            onView(withId(R.id.buttonMatchHistory)).perform(click());
            scenario.onActivity(a -> {
                a.pendingOffers.onSuccess(ManagerHomeFigmaPreviewActivity.offers());
                assertEquals(View.GONE, a.findViewById(R.id.panelMatchBoard).getVisibility());
                assertEquals(0, ((ListView) a.findViewById(R.id.listMatchOffers)).getCount());
            });
            onView(withId(R.id.buttonMatchReturn)).perform(click());
            onView(withId(R.id.textMatchState)).check(matches(withText(R.string.match_loading)));
        }
        try (var scenario = launch("match-error")) {
            onView(withId(R.id.textMatchState)).check(matches(withText(R.string.match_unavailable)));
            scenario.onActivity(a -> a.retrySucceeds = true);
            onView(withId(R.id.buttonMatchRefresh)).perform(click());
            open();
            pressBack();
            onView(withId(R.id.listMatchOffers)).check(matches(isDisplayed()));
        }
    }

    @Test public void filterUsesOnlyConfirmedHospitalAddressesAndReusesTheLookup() {
        try (var scenario = launch("match-success")) {
            scenario.onActivity(a -> assertEquals(0, a.hospitalSearches));
            onView(withId(R.id.buttonMatchFilter)).perform(click());
            capture("regions");
            onView(withText("종로구")).inRoot(isDialog()).perform(scrollTo(), click());
            onView(withId(R.id.buttonMatchClose)).inRoot(isDialog()).perform(click());
            scenario.onActivity(a -> assertEquals(6, ((ListView) a.findViewById(R.id.listMatchOffers)).getCount()));
            onView(withId(R.id.buttonMatchFilter)).perform(click());
            onView(withText("종로구")).inRoot(isDialog()).perform(scrollTo(), click());
            onView(withId(R.id.buttonMatchApply)).inRoot(isDialog()).perform(click());
            scenario.onActivity(a -> assertEquals(2, ((ListView) a.findViewById(R.id.listMatchOffers)).getCount()));
            open();
            onView(withText("서울 종로구 검증로 1")).check(matches(isDisplayed()));
            scenario.onActivity(a -> assertEquals(6, a.hospitalSearches));
        }
        try (var scenario = launch("match-map-missing")) {
            open();
            onView(withId(R.id.buttonMatchLocation)).perform(click());
            onView(withText(R.string.match_map_unknown)).inRoot(isDialog()).check(matches(isDisplayed()));
            capture("missing-map");
            onView(withId(R.id.buttonMatchClose)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.buttonMatchSubmit)).check(matches(isEnabled()));
            scenario.onActivity(a -> assertEquals(1, a.hospitalSearches));
        }
    }

    @Test public void calendarAndTimeFilterUseTheMeetingTime() {
        try (var scenario = launch("match-success")) {
            onView(withId(R.id.buttonMatchCalendar)).perform(click());
            onView(withId(R.id.scrollMatchCalendar)).check(matches(isDisplayed()));
            capture("calendar");
            onView(withContentDescription(containsString("6건"))).perform(scrollTo(), click());
            onView(withId(R.id.buttonMatchHistory)).check(matches(not(isDisplayed())));
            onView(withId(R.id.buttonMatchDayHistory)).check(matches(isDisplayed()));
            capture("selected");
            // 날짜 선택 시 목록이 자동으로 이동하므로, 행을 누르기 전에 스크롤이 끝나야 한다.
            BookingWindow.awaitIdle();
            onView(allOf(withId(R.id.textMatchClock), withText("13:00"))).perform(scrollTo(), click());
            onView(withId(R.id.buttonMatchSubmit)).check(matches(isDisplayed()));
            pressBack();
            onView(withId(R.id.buttonMatchNext)).perform(scrollTo(), click());
            onView(withId(R.id.layoutMatchDay)).check(matches(not(isDisplayed())));
            onView(withId(R.id.buttonMatchHistory)).check(matches(isDisplayed()));
            onView(withId(R.id.buttonMatchCalendar)).perform(click());
            onView(withId(R.id.buttonMatchFilter)).perform(click());
            onView(withText(R.string.match_day)).inRoot(isDialog()).perform(click());
            capture("dates");
            onView(withText(R.string.match_time)).inRoot(isDialog()).perform(click());
            capture("time");
            onView(withId(R.id.buttonMatchApply)).inRoot(isDialog()).check(matches(not(isEnabled())));
            onView(withId(R.id.pickMatchPeriod)).inRoot(isDialog()).check((view, missing) -> {
                ((NumberPicker) view).setValue(1);
                ((NumberPicker) view.getRootView().findViewById(R.id.pickMatchHour)).setValue(1);
            }).perform(click());
            onView(withId(R.id.buttonMatchApply)).inRoot(isDialog()).perform(click());
            scenario.onActivity(a -> assertEquals(1, ((ListView) a.findViewById(R.id.listMatchOffers)).getCount()));
            onView(withId(R.id.buttonMatchCalendar)).perform(click());
            onView(withContentDescription(containsString("1건"))).perform(scrollTo(), click());
            BookingWindow.awaitIdle();
            onView(allOf(withId(R.id.textMatchClock), withText("13:00"))).perform(scrollTo());
            onView(withId(R.id.buttonMatchFilter)).perform(click());
            onView(withId(R.id.buttonMatchReset)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.buttonMatchApply)).inRoot(isDialog()).perform(click());
            onView(withContentDescription(containsString("6건"))).perform(scrollTo());
            onView(withId(R.id.buttonMatchCalendar)).perform(click());
            scenario.onActivity(a -> assertEquals(6, ((ListView) a.findViewById(R.id.listMatchOffers)).getCount()));
        }
    }

    @Test public void combinedFiltersOnlySendSexAndAgeOnApplyAndResetRestoresAllOffers() {
        try (var scenario = launch("match-filters")) {
            onView(withId(R.id.buttonMatchFilter)).perform(click());
            onView(withText("종로구")).inRoot(isDialog()).perform(scrollTo(), click());
            onView(withText("성북구")).inRoot(isDialog()).perform(scrollTo(), click());
            onView(withText(R.string.match_day)).inRoot(isDialog()).perform(click());
            onView(withContentDescription(containsString("6건"))).inRoot(isDialog()).perform(scrollTo(), click());
            onView(withText(R.string.match_filter_people)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.textMatchAges)).inRoot(isDialog()).check(matches(withText(R.string.match_filter_all_ages)));
            onView(withId(R.id.buttonMatchFemale)).inRoot(isDialog()).perform(scrollTo(), click());
            onView(withId(R.id.sliderMatchAge)).inRoot(isDialog()).check((view, missing) ->
                    ((RangeSlider) view).setValues(40f, 90f));
            onView(withId(R.id.textMatchAges)).inRoot(isDialog()).check(matches(withText("40대 ~ 80대 이상")));
            capture("people");
            scenario.onActivity(a -> assertEquals(1, a.offerLoads));
            onView(withId(R.id.buttonMatchApply)).inRoot(isDialog()).perform(click());
            scenario.onActivity(a -> {
                assertEquals(2, a.offerLoads);
                assertEquals("FEMALE", a.filterSex);
                assertEquals(Integer.valueOf(40), a.filterMinAge);
                assertNull(a.filterMaxAge);
                assertEquals(1, ((ListView) a.findViewById(R.id.listMatchOffers)).getCount());
            });
            onView(withId(R.id.buttonMatchFilter)).perform(click());
            onView(withText(R.string.match_filter_people)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.buttonMatchFemale)).inRoot(isDialog()).check(matches(isChecked()));
            onView(withId(R.id.buttonMatchReset)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.buttonMatchClose)).inRoot(isDialog()).perform(click());
            scenario.onActivity(a -> {
                assertEquals(2, a.offerLoads);
                assertEquals(1, ((ListView) a.findViewById(R.id.listMatchOffers)).getCount());
            });
            onView(withId(R.id.buttonMatchFilter)).perform(click());
            onView(withId(R.id.buttonMatchReset)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.buttonMatchApply)).inRoot(isDialog()).perform(click());
            scenario.onActivity(a -> {
                assertEquals(3, a.offerLoads);
                assertNull(a.filterSex);
                assertNull(a.filterMinAge);
                assertNull(a.filterMaxAge);
                assertEquals(6, ((ListView) a.findViewById(R.id.listMatchOffers)).getCount());
                assertEquals(0, a.matchDetailLoads);
            });
        }
    }

    @Test public void failedFilterCannotShowStaleOffersAndCanReset() {
        try (var scenario = launch("match-filter-error")) {
            onView(withId(R.id.buttonMatchFilter)).perform(click());
            onView(withText(R.string.match_filter_people)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.buttonMatchMale)).inRoot(isDialog()).perform(scrollTo(), click());
            onView(withId(R.id.buttonMatchApply)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.textMatchState)).check(matches(withText(R.string.match_unavailable)));
            scenario.onActivity(a -> assertEquals(0, ((ListView) a.findViewById(R.id.listMatchOffers)).getCount()));
            onView(withId(R.id.buttonMatchFilter)).perform(click());
            onView(withId(R.id.buttonMatchReset)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.buttonMatchApply)).inRoot(isDialog()).perform(click());
            scenario.onActivity(a -> assertEquals(6, ((ListView) a.findViewById(R.id.listMatchOffers)).getCount()));
        }
    }

    @Test public void failedCalendarFilterLeavesRetryAvailableAndBackReturnsHome() {
        try (var scenario = launch("match-filter-error")) {
            onView(withId(R.id.buttonMatchFilter)).perform(click());
            onView(withText("종로구")).inRoot(isDialog()).perform(scrollTo(), click());
            onView(withId(R.id.buttonMatchApply)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.buttonMatchCalendar)).perform(click());
            onView(withId(R.id.scrollMatchCalendar)).check(matches(isDisplayed()));
            onView(withId(R.id.buttonMatchFilter)).perform(click());
            onView(withText(R.string.match_filter_people)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.buttonMatchMale)).inRoot(isDialog()).perform(scrollTo(), click());
            onView(withId(R.id.buttonMatchApply)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.textMatchState)).check(matches(withText(R.string.match_unavailable)));
            onView(withId(R.id.buttonMatchRefresh)).check(matches(isEnabled()));
            onView(withId(R.id.buttonMatchFilter)).check(matches(isEnabled()));
            pressBack();
            onView(withId(R.id.managerContentContainer)).check(matches(isDisplayed()));
        }
    }

    @Test public void ninthHospitalIsNotRuledOutAndSearchFailureCanRetryWithoutRefreshingOffers() {
        try (var scenario = launch("match-filter-pages")) {
            onView(withId(R.id.buttonMatchFilter)).perform(click());
            onView(withText("종로구")).inRoot(isDialog()).perform(scrollTo(), click());
            onView(withText(R.string.match_filter_people)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.buttonMatchFemale)).inRoot(isDialog()).perform(scrollTo(), click());
            onView(withId(R.id.buttonMatchApply)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.textMatchState)).check(matches(not(isDisplayed())));
            scenario.onActivity(a -> assertEquals(6 + 8, a.hospitalSearches));
            onView(withId(R.id.buttonMatchResolveRegions)).check(matches(withText(containsString("1곳 확인"))))
                    .perform(click());
            onView(withId(R.id.textMatchState)).check(matches(not(isDisplayed())));
            scenario.onActivity(a -> a.retrySucceeds = true);
            onView(withId(R.id.buttonMatchResolveRegions)).check(matches(withText(containsString("검색 실패"))))
                    .perform(click());
            onView(withId(R.id.buttonMatchResolveRegions)).check(matches(not(isDisplayed())));
            onView(withText("추가검증병원9")).check(matches(isDisplayed()));
            scenario.onActivity(a -> {
                assertEquals(2, a.offerLoads);
                assertEquals(6 + 8 + 2, a.hospitalSearches);
                assertEquals(1, ((ListView) a.findViewById(R.id.listMatchOffers)).getCount());
            });
        }
    }

    private static void capture(String name) {
        if (!"1".equals(InstrumentationRegistry.getArguments().getString("matchScreens"))) return;
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        instrumentation.waitForIdleSync();
        try { instrumentation.getUiAutomation().waitForIdle(400, 5000); }
        catch (TimeoutException e) { throw new AssertionError(e); }
        Bitmap bitmap = instrumentation.getUiAutomation().takeScreenshot();
        assertNotNull(bitmap);
        File target = new File(instrumentation.getTargetContext().getCacheDir(), "match-" + name + ".png");
        try (var stream = new FileOutputStream(target)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream));
        } catch (Exception error) { throw new AssertionError(error); }
        finally { bitmap.recycle(); }
    }
}
