package com.example.bodeul.debug;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.*;

import android.content.Context;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import com.example.bodeul.R;
import com.example.bodeul.domain.model.BookingHospitalSelection;
import com.example.bodeul.domain.model.BookingMeetingLocationSelection;
import com.example.bodeul.domain.model.BookingPlace;
import com.example.bodeul.ui.booking.BookingLocationSelectorActivity;
import java.util.List;
import org.junit.Test;

public class VisitPlaceTest {
    private static final BookingHospitalSelection HOSPITAL = new BookingHospitalSelection("검증병원", "내과", 37.5, 127);

    private BookingResultScenario<VisitPlacePreviewActivity> open() {
        Context c = ApplicationProvider.getApplicationContext();
        BookingResultScenario<VisitPlacePreviewActivity> scenario = BookingResultScenario.open(VisitPlacePreviewActivity.class, BookingLocationSelectorActivity.createIntent(c, HOSPITAL,
                new BookingMeetingLocationSelection("custom", "기존 장소")).setClass(c, VisitPlacePreviewActivity.class));
        WindowSettled.await();
        return scenario;
    }

    private void query(String text) {
        onView(withId(R.id.inputBookingMeetingManual)).perform(replaceText(text), closeSoftKeyboard());
        onView(withId(R.id.visitSearchButton)).perform(click());
    }

    private void result(BookingResultScenario<VisitPlacePreviewActivity> scenario, String expected) {
        WindowSettled.await();
        onView(withId(R.id.buttonBookingLocationConfirm)).perform(click());
        assertEquals(expected, BookingLocationSelectorActivity.parseResult(
                scenario.getResult().getResultData()).getMeetingPlace());
    }

    @Test public void newSelectionDoesNotAssumeFirstHospitalOrStation() {
        Context c = ApplicationProvider.getApplicationContext();
        try (ActivityScenario<VisitPlacePreviewActivity> scenario = ActivityScenario.launch(
                BookingLocationSelectorActivity.createIntent(c, HOSPITAL, new BookingMeetingLocationSelection("", ""))
                        .setClass(c, VisitPlacePreviewActivity.class))) {
            scenario.recreate();
            WindowSettled.await();
            onView(withId(R.id.buttonBookingLocationConfirm)).check(matches(not(isEnabled())));
            onView(withText("예시역")).perform(click());
            onView(withId(R.id.buttonBookingLocationConfirm)).check(matches(isEnabled()));
        }
    }

    @Test public void stationRequiresConfirmationAndSurvivesRecreation() {
        try (var scenario = open()) {
            onView(withText("예시역")).perform(click());
            scenario.recreate();
            result(scenario, "예시역 (예시로 12)");
        }
    }

    @Test public void farResultAndDismissKeepOriginal() {
        try (var scenario = open()) {
            onView(withId(R.id.buttonBookingLocationManual)).perform(click());
            query("멀리");
            onView(withText("먼 광장")).perform(scrollTo(), click());
            onView(withId(R.id.buttonConfirmBookingMeetingManual)).check(matches(not(isDisplayed())));
            scenario.recreate();
            onView(withId(R.id.inputBookingMeetingManual)).check(matches(withText("멀리")));
            onView(withId(R.id.buttonConfirmBookingMeetingManual)).check(matches(not(isDisplayed())));
            onView(withId(R.id.buttonCloseBookingMeetingManual)).perform(click());
            result(scenario, "기존 장소");
        }
    }

    @Test public void onlyExplicitSearchAndLatestReplyCanChangeMeetingPlace() {
        try (var scenario = open()) {
            onView(withId(R.id.buttonBookingLocationManual)).perform(click());
            onView(withId(R.id.inputBookingMeetingManual)).perform(replaceText("전송하지 않는 메모"), closeSoftKeyboard());
            scenario.onActivity(a -> assertEquals(1, a.places.calls));
            query("지연");
            query("광장");
            scenario.onActivity(a -> a.places.pending.onSuccess(List.of(new BookingPlace(
                    HOSPITAL, "지나간 결과", "", 37.5, 127, 5000))));
            onView(withText("가까운 광장")).perform(scrollTo(), click());
            result(scenario, "가까운 광장 (예시로 12)");
        }
    }

    @Test public void failedSearchKeepsManualEntryWithoutRetyping() {
        try (var scenario = open()) {
            onView(withId(R.id.buttonBookingLocationManual)).perform(click());
            scenario.onActivity(a -> a.places.fail = true);
            query("로비 중앙");
            onView(withId(R.id.buttonConfirmBookingMeetingManual)).perform(click());
            result(scenario, "로비 중앙");
        }
    }

    @Test public void emptyResultCanRetryAndMapDoesNotChoose() {
        try (var scenario = open()) {
            onView(withId(R.id.buttonBookingLocationManual)).perform(click());
            query("없음");
            onView(withText(R.string.visit_search_empty)).check(matches(isDisplayed()));
            onView(withId(R.id.buttonConfirmBookingMeetingManual)).check(matches(isEnabled()));
            scenario.onActivity(a -> a.places.fail = true);
            query("광장");
            onView(withId(R.id.visitPlaceRetry)).perform(scrollTo(), click());
            onView(withId(R.id.buttonConfirmBookingMeetingManual)).check(matches(not(isDisplayed())));
            onView(withId(R.id.visitPlaceMap)).perform(scrollTo(), click());
            onView(withId(R.id.visitMapPlace)).check(matches(withText("가까운 광장")));
            onView(withId(R.id.buttonMatchClose)).perform(click());
            onView(withId(R.id.buttonCloseBookingMeetingManual)).perform(click());
            result(scenario, "기존 장소");
        }
    }
}
